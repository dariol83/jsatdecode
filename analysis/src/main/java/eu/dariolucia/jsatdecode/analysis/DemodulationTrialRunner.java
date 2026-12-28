package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/** Bounded asynchronous fan-out for one channel. Never call provider code on the input thread. */
public final class DemodulationTrialRunner implements AutoCloseable {
    /** A current-generation provider result or failure, with the input block's source index. */
    public record Event(long trialId,long generation,long firstInputIndex,SignalDemodulatorFactory.Output output,String failure) { }
    private record Work(ChannelData data,long epoch) { }
    private static final class Entry {
        final long id;final String provider;final SignalDemodulatorFactory.Family family;final SignalDemodulatorFactory.Trial trial;
        final java.util.concurrent.atomic.AtomicBoolean closed=new java.util.concurrent.atomic.AtomicBoolean();volatile boolean active=true;
        long generation=-1,end;int decimation,delay;double sampleRate;
        final java.util.concurrent.ExecutorService executor=java.util.concurrent.Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"demodulation-provider");t.setDaemon(true);return t;});
        Entry(long id,String provider,SignalDemodulatorFactory.Family family,SignalDemodulatorFactory.Trial trial){this.id=id;this.provider=provider;this.family=family;this.trial=trial;}
    }
    private final Object lock=new Object();
    private final LinkedHashMap<Long,Entry> entries=new LinkedHashMap<>();
    private final List<java.util.concurrent.ExecutorService> retired=new ArrayList<>();
    private final ArrayBlockingQueue<Work> input=new ArrayBlockingQueue<>(2);
    private final ArrayBlockingQueue<Event> results=new ArrayBlockingQueue<>(4);
    private final ConcurrentLinkedQueue<Entry> toClose=new ConcurrentLinkedQueue<>();
    private final AtomicLong inputDrops=new AtomicLong(),resultDrops=new AtomicLong();
    private final Thread worker;private final long deadlineMillis;private long nextId=1,epoch,generation=-1;private boolean closed;
    /** Starts a daemon worker. Trials are created on the caller's management thread. */
    public DemodulationTrialRunner(){this(750);}
    /** Per-provider call deadline in milliseconds, between 50 and 5000. */
    public DemodulationTrialRunner(long deadlineMillis){if(deadlineMillis<50 || deadlineMillis>5000)throw new IllegalArgumentException("Deadline must be 50–5000 ms");this.deadlineMillis=deadlineMillis;worker=new Thread(this::run,"demodulation-trials");worker.setDaemon(true);worker.start();}
    /** Adds one independent trial; no more than four active or failed trials are retained. */
    public long add(SignalDemodulatorFactory factory,SignalDemodulatorFactory.Configuration configuration) {
        return addInternal(factory,configuration,null);
    }
    /** Adds a trial with immutable provider-specific settings under the same construction deadline. */
    public long add(SignalDemodulatorFactory factory,SignalDemodulatorFactory.Configuration configuration,java.util.Map<String,Double> parameters) {
        return addInternal(factory,configuration,Objects.requireNonNull(parameters));
    }
    private synchronized long addInternal(SignalDemodulatorFactory factory,SignalDemodulatorFactory.Configuration configuration,java.util.Map<String,Double> parameters) {
        Objects.requireNonNull(factory);Objects.requireNonNull(configuration);
        var settings=parameters==null?null:java.util.Map.copyOf(parameters);
        if(settings!=null && (settings.size()>16 || settings.entrySet().stream().anyMatch(e->!e.getKey().matches("[a-z][a-z0-9_]{0,47}") || !Double.isFinite(e.getValue()))))
            throw new IllegalArgumentException("Invalid provider parameters");
        synchronized(lock){retired.removeIf(java.util.concurrent.ExecutorService::isTerminated);if(closed || entries.size()>=4 || !retired.isEmpty())throw new IllegalStateException("Trial runner closed, full, or awaiting provider termination");}
        var executor=java.util.concurrent.Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"demodulation-construction");t.setDaemon(true);return t;});
        final class Construction { boolean abandoned; SignalDemodulatorFactory.Trial trial; }
        var state=new Construction();
        record Created(String provider,SignalDemodulatorFactory.Trial trial) { }
        var future=executor.submit(()->{
            var descriptor=Objects.requireNonNull(factory.descriptor());
            if(descriptor.spiVersion()!=SignalDemodulatorFactory.SPI_VERSION || !descriptor.families().contains(configuration.family()))
                throw new IllegalArgumentException("Provider does not advertise requested family or SPI");
            var trial=Objects.requireNonNull(settings==null?factory.create(configuration):factory.create(configuration,settings));
            synchronized(state){if(state.abandoned){trial.close();return null;}state.trial=trial;}
            return new Created(descriptor.id(),trial);
        });
        Created created;
        try { created=future.get(deadlineMillis,TimeUnit.MILLISECONDS); }
        catch(InterruptedException | java.util.concurrent.TimeoutException e){
            synchronized(state){state.abandoned=true;if(state.trial!=null)try{executor.submit(state.trial::close);}catch(RuntimeException ignored){}}
            future.cancel(true);executor.shutdown();synchronized(lock){retired.add(executor);}
            if(e instanceof InterruptedException)Thread.currentThread().interrupt();
            throw new IllegalStateException("Provider construction exceeded deadline or was interrupted",e);
        } catch(java.util.concurrent.ExecutionException e){executor.shutdown();throw new IllegalStateException("Provider construction failed",e.getCause());}
        executor.shutdown();
        synchronized(lock){retired.removeIf(java.util.concurrent.ExecutorService::isTerminated);if(!closed && entries.size()<4 && retired.isEmpty()){long id=nextId++;entries.put(id,new Entry(id,created.provider(),configuration.family(),created.trial()));return id;}}
        created.trial().close();throw new IllegalStateException("Trial runner closed or full");
    }
    /** Requests cancellation; a currently running provider must cooperate before it can be closed. */
    public boolean cancel(long id){synchronized(lock){var entry=entries.remove(id);if(entry==null)return false;entry.active=false;results.removeIf(e->e.trialId()==id);toClose.add(entry);return true;}}
    /** Returns whether a retained trial can still accept work. */
    public boolean isActive(long id){synchronized(lock){var entry=entries.get(id);return entry!=null && entry.active;}}
    /** Nonblocking bounded handoff. A rejected input is counted; later input must retain its true source index. */
    public boolean offer(ChannelData data){Objects.requireNonNull(data);if(data.size()>65536)throw new IllegalArgumentException("At most 65536 samples");
        synchronized(lock){if(closed)return false;if(generation>=0 && data.generation()<generation){inputDrops.incrementAndGet();return false;}if(generation!=data.generation()){generation=data.generation();epoch++;results.clear();}
            boolean accepted=input.offer(new Work(data,epoch));if(!accepted)inputDrops.incrementAndGet();return accepted;}}
    /** Discards queued and in-flight work after a channel configuration change. */
    public void invalidate() { synchronized(lock) { if(closed) throw new IllegalStateException("Trial runner closed"); epoch++; generation=-1; input.clear(); results.clear(); } }
    /** Removes one result. Data and output are immutable and may be retained by the caller. */
    public Event poll(){synchronized(lock){return results.poll();}}
    public long droppedInputBlocks(){return inputDrops.get();}
    public long droppedResults(){return resultDrops.get();}
    private void run(){try{while(true){drainClosed();Work work;
            try{work=input.poll(100,TimeUnit.MILLISECONDS);}catch(InterruptedException e){synchronized(lock){if(closed)break;}continue;}
            synchronized(lock){if(closed)break;if(work==null || work.epoch()!=epoch)continue;}
            List<Entry> copy;synchronized(lock){copy=new ArrayList<>(entries.values());}
            for(var entry:copy){if(!entry.active)continue;SignalDemodulatorFactory.Output out=null;String failure=null;
                var future=entry.executor.submit(()->process(entry,work.data()));
                try {out=future.get(deadlineMillis,TimeUnit.MILLISECONDS);}
                catch(java.util.concurrent.TimeoutException e){future.cancel(true);scheduleClose(entry);failure="Provider exceeded "+deadlineMillis+" ms deadline";entry.active=false;}
                catch(InterruptedException e){future.cancel(true);scheduleClose(entry);Thread.currentThread().interrupt();failure="Provider interrupted";entry.active=false;}
                catch(java.util.concurrent.ExecutionException | RuntimeException e){failure=e.toString();entry.active=false;toClose.add(entry);}
                synchronized(lock){if(closed || work.epoch()!=epoch || entries.get(entry.id)!=entry)continue;
                    if(!results.offer(new Event(entry.id,work.data().generation(),work.data().firstInputIndex(),out,failure)))resultDrops.incrementAndGet();}
            }
        }}finally{List<Entry> remaining;synchronized(lock){remaining=new ArrayList<>(entries.values());entries.clear();input.clear();results.clear();}
            for(var e:remaining)if(e.active){e.active=false;toClose.add(e);}drainClosed();}}
    private SignalDemodulatorFactory.Output process(Entry entry,ChannelData data) {
        SignalDemodulatorFactory.Output out=null;
        var d=data;boolean same=entry.generation==d.generation() && entry.decimation==d.decimation()
                            && entry.delay==d.delayInputSamples() && entry.sampleRate==d.sampleRate();
                    if(same && d.firstInputIndex()<entry.end)out=new SignalDemodulatorFactory.Output(entry.provider,entry.family,"OVERLAP",
                            "Overlapping block rejected by trial runner",d.generation(),d.delayInputSamples(),d.decimation(),false,List.of());
                    else {
                        if(entry.generation>=0 && (!same || d.firstInputIndex()!=entry.end || d.transientSamples()>0))entry.trial.reset();
                        long end=Math.addExact(d.firstInputIndex(),Math.multiplyExact((long)d.size(),d.decimation()));
                        out=Objects.requireNonNull(entry.trial.accept(d),"Null trial output");
                        if(out.generation()!=d.generation() || !out.providerId().equals(entry.provider) || out.family()!=entry.family)
                            throw new IllegalStateException("Mismatched trial output identity or generation");
                        if(out.status().equals("INVALID") || out.status().equals("UNSUPPORTED") || out.status().equals("OVERLAP")){entry.trial.reset();entry.generation=-1;}
                        else {entry.generation=d.generation();entry.end=end;entry.decimation=d.decimation();entry.delay=d.delayInputSamples();entry.sampleRate=d.sampleRate();}
                    }
        return out;
    }
    private void scheduleClose(Entry e){if(e.closed.compareAndSet(false,true)){try{e.executor.submit(e.trial::close);}catch(RuntimeException ignored){}e.executor.shutdown();synchronized(lock){retired.add(e.executor);}}}
    private void drainClosed(){Entry e;while((e=toClose.poll())!=null)if(e.closed.compareAndSet(false,true)) {
        if(!e.executor.isShutdown())try{var f=e.executor.submit(e.trial::close);try{f.get(deadlineMillis,TimeUnit.MILLISECONDS);}catch(Exception ex){f.cancel(true);}}catch(RuntimeException ignored){}finally{e.executor.shutdownNow();if(!e.executor.isTerminated())synchronized(lock){retired.add(e.executor);}}
    }}
    /** Stops admission and requests cancellation; waits at most one second for cooperative providers. */
    @Override public void close(){synchronized(lock){if(closed)return;closed=true;input.clear();results.clear();}worker.interrupt();
        try{worker.join(1000);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
}
