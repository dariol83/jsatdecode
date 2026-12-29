package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Owns trial calls on a dedicated consumer when the scanner supports channel streaming. */
final class ManagedLiveTrials implements AutoCloseable {
    record View(String status, AutomaticTrialFactory.Observation observation, boolean assisted, Map<String,Double> parameters) { }
    private final SignalScannerFactory.Session scanner;
    private final LiveAutomaticTrials trials;
    private final SignalScannerFactory.ChannelStream stream;
    private final Thread worker;
    private final AtomicReference<View> view = new AtomicReference<>();
    private volatile boolean closed;

    ManagedLiveTrials(SignalScannerFactory.Session scanner, LiveAutomaticTrials trials) {
        this.scanner=scanner; this.trials=trials;
        SignalScannerFactory.ChannelStream candidate;
        try { candidate=scanner.subscribeChannel(trials.channelId()); }
        catch (UnsupportedOperationException unavailable) { candidate=null; }
        catch (RuntimeException failure) { trials.close(); throw failure; }
        stream=candidate;
        view.set(new View("Waiting for channel samples",null,trials.assisted(),Map.of()));
        if(stream==null) worker=null;
        else { worker=new Thread(this::run,"inspector-trial-stream");worker.setDaemon(true);worker.start(); }
    }
    long channelId(){return trials.channelId();}
    View poll() {
        if(worker==null && !closed) publish(trials.advance(scanner.channelData(channelId()),scanner.latestFeatures()),0);
        View current=view.get();
        if(current.observation()!=null) {
            long generation=current.observation().output().generation();
            boolean valid=scanner.channels().stream().anyMatch(c->c.id()==channelId() && c.generation()==generation);
            if(!valid || trials.requiresEvidence() && scanner.latestFeatures()==null)
                return new View("Waiting for current channel evidence",null,current.assisted(),Map.of());
        }
        return current;
    }
    private void publish(String status,long skipped) {
        String suffix=stream==null?"":"; stream blocks dropped "+stream.droppedBlocks()+"; blocks awaiting evidence "+skipped;
        view.set(new View(status+suffix,trials.observation(),trials.assisted(),trials.parameters()));
    }
    private void run() {
        var batch=new Batch(); long skipped=0, lastFlush=System.nanoTime();
        try {
            while(!closed && !stream.isClosed()) {
                ChannelData data=stream.poll(); long now=System.nanoTime();
                if(data!=null) {
                    var evidence=scanner.latestFeatures();
                    if(trials.requiresEvidence() && (evidence==null || evidence.channelId()!=channelId()
                            || evidence.generation()!=data.generation() || evidence.sampleRate()!=data.sampleRate())) {
                        if(batch.size>0) { publish(trials.advance(batch.take(),evidence),skipped);lastFlush=now; }
                        trials.invalidateEvidence(); skipped++;
                        publish("Waiting for matching RF evidence",skipped);
                    } else {
                        if(!batch.canAdd(data)) { publish(trials.advance(batch.take(),evidence),skipped);lastFlush=now; }
                        batch.add(data);
                        if(batch.size>=8192) { publish(trials.advance(batch.take(),evidence),skipped);lastFlush=now; }
                    }
                } else {
                    if(batch.size>0 && now-lastFlush>=20_000_000L) {
                        publish(trials.advance(batch.take(),scanner.latestFeatures()),skipped);lastFlush=now;
                    } else if(batch.size==0) publish(trials.refresh(),skipped);
                    Thread.sleep(2);
                }
            }
            if(!closed) view.set(new View("Channel stream stopped"+(stream.failure()==null?"":": "+stream.failure()),null,trials.assisted(),Map.of()));
        } catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); }
        catch(RuntimeException failure) { view.set(new View("Live trial stream failed: "+failure.getMessage(),null,trials.assisted(),Map.of())); }
        finally { stream.close();trials.close(); }
    }
    @Override public void close() {
        closed=true;
        if(worker==null) trials.close();
        else { stream.close();worker.interrupt();try { worker.join(1000); } catch(InterruptedException e) { Thread.currentThread().interrupt(); } }
    }

    /** Coalesces only adjacent blocks with identical extraction metadata. */
    static final class Batch {
        private final float[] samples=new float[131072];
        private ChannelData first; int size;
        boolean canAdd(ChannelData data) {
            return size==0 || size+data.size()<=65536 && data.generation()==first.generation()
                    && data.sampleRate()==first.sampleRate() && data.decimation()==first.decimation()
                    && data.delayInputSamples()==first.delayInputSamples() && data.transientSamples()==0
                    && data.firstInputIndex()==first.firstInputIndex()+(long)size*first.decimation();
        }
        void add(ChannelData data) {
            if(!canAdd(data) || data.size()>65536)throw new IllegalArgumentException("Non-contiguous channel block");
            if(size==0) first=data;
            for(int i=0;i<data.size();i++){samples[2*(size+i)]=data.i(i);samples[2*(size+i)+1]=data.q(i);}
            size+=data.size();
        }
        ChannelData take() {
            if(size==0)throw new IllegalStateException("Empty batch");
            var result=new ChannelData(java.util.Arrays.copyOf(samples,size*2),first.firstInputIndex(),first.timestampNanos(),
                    first.generation(),first.sampleRate(),first.decimation(),first.delayInputSamples(),first.transientSamples());
            size=0;first=null;return result;
        }
    }
}
