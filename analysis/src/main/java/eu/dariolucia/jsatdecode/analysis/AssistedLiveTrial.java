package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.Map;
import java.util.Objects;

/** Management-thread-owned, bounded live trial with explicit user-supplied settings. */
final class AssistedLiveTrial implements AutomaticTrialFactory.Session {
    private final DemodulationTrialRunner runner; private final long trialId;
    private final SignalDemodulatorFactory.Configuration configuration; private final Map<String,Double> parameters;
    private AutomaticTrialFactory.Observation latest;
    private long generation=-1,end=-1,minOutputIndex=Long.MAX_VALUE;private int decimation,delay;private boolean closed;
    AssistedLiveTrial(long channelId,SignalDemodulatorFactory provider,SignalDemodulatorFactory.Configuration configuration,Map<String,Double> parameters){
        if(channelId<1)throw new IllegalArgumentException("Invalid channel identity");
        this.configuration=Objects.requireNonNull(configuration);this.parameters=Map.copyOf(parameters);
        runner=new DemodulationTrialRunner(750);
        try{trialId=runner.add(provider,configuration,this.parameters);}catch(RuntimeException e){runner.close();throw e;}
    }
    @Override public boolean requiresEvidence(){return false;}
    @Override public boolean assisted(){return true;}
    @Override public Map<String,Double> providerParameters(){return parameters;}
    @Override public void update(SignalFeatureFactory.Snapshot evidence){Objects.requireNonNull(evidence);}
    @Override public boolean offer(ChannelData data){
        if(closed)throw new IllegalStateException("Trial closed");Objects.requireNonNull(data);
        if(data.sampleRate()!=configuration.sampleRate())throw new IllegalArgumentException("Channel sample rate changed; restart assisted trial");
        if(generation>=0 && data.generation()<generation)return false;
        if(generation==data.generation() && end>=0 && data.firstInputIndex()<end)throw new IllegalArgumentException("Overlapping channel input");
        long nextEnd=Math.addExact(data.firstInputIndex(),Math.multiplyExact((long)data.size(),data.decimation()));
        boolean changed=generation!=data.generation() || end<0 || data.firstInputIndex()!=end || decimation!=data.decimation()
                || delay!=data.delayInputSamples() || data.transientSamples()>0;
        if(changed){latest=null;minOutputIndex=data.firstInputIndex();runner.invalidate();}
        generation=data.generation();decimation=data.decimation();delay=data.delayInputSamples();end=nextEnd;
        boolean accepted=runner.offer(data);
        if(!accepted){latest=null;minOutputIndex=end;}
        return accepted;
    }
    @Override public String poll(){
        if(closed)throw new IllegalStateException("Trial closed");
        var event=runner.poll();if(event==null)return null;
        if(event.failure()!=null){latest=null;return "Assisted trial "+trialId+": "+event.failure();}
        var output=event.output();
        boolean current=event.generation()==generation && event.firstInputIndex()>=minOutputIndex;
        if(current && (output.reset() || output.status().equals("INVALID") || output.status().equals("UNSUPPORTED") || output.status().equals("OVERLAP")))latest=null;
        if(current && !output.status().equals("INVALID") && !output.status().equals("UNSUPPORTED") && !output.status().equals("OVERLAP") && !output.symbols().isEmpty())
            latest=new AutomaticTrialFactory.Observation(trialId,configuration,output);
        return "Assisted trial "+trialId+" "+output.family()+" "+output.status()+": "+output.symbols().size()+" tentative symbols; "+output.explanation();
    }
    @Override public String status(){
        boolean active=runner.isActive(trialId);if(!active)latest=null;
        return "Assisted trial "+(active?"active":"stopped")+", dropped input blocks "+runner.droppedInputBlocks()+", results "+runner.droppedResults();
    }
    @Override public AutomaticTrialFactory.Observation latestObservation(){return latest;}
    @Override public void close(){if(!closed){closed=true;latest=null;runner.close();}}
}
