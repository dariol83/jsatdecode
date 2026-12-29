package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;
import java.util.List;

/** Default analysis-module bridge for the Inspector's optional automatic trial service. */
public final class StandardAutomaticTrialFactory implements AutomaticTrialFactory {
    @Override public Session create(long channelId, List<SignalDemodulatorFactory> providers) {
        return new Session() {
            private Observation latest; private java.util.Map<String,Double> latestParameters=java.util.Map.of();
            private long generation=-1,revision=-1,end=-1,minOutputIndex=Long.MAX_VALUE; private int decimation,delay; private double rate;
            private final AutomaticDemodulationTrials trials = new AutomaticDemodulationTrials(channelId, providers, 750);
            @Override public void update(SignalFeatureFactory.Snapshot evidence) {
                trials.update(evidence);
                if(generation!=evidence.generation() || revision!=evidence.configurationRevision() || rate!=evidence.sampleRate()) { latest=null;latestParameters=java.util.Map.of();end=-1;minOutputIndex=Long.MAX_VALUE; }
                generation=evidence.generation(); revision=evidence.configurationRevision(); rate=evidence.sampleRate();
            }
            @Override public boolean offer(ChannelData data) {
                if(end<0 || end!=data.firstInputIndex() || decimation!=data.decimation() || delay!=data.delayInputSamples() || data.transientSamples()>0) {
                    latest=null;minOutputIndex=data.firstInputIndex();
                }
                boolean accepted=trials.offer(data);
                end=Math.addExact(data.firstInputIndex(),Math.multiplyExact((long)data.size(),data.decimation()));
                if(!accepted){latest=null;minOutputIndex=end;}
                decimation=data.decimation();delay=data.delayInputSamples();
                return accepted;
            }
            @Override public String poll() {
                var event=trials.poll(); if(event==null)return null;
                if(event.failure()!=null){if(latest!=null && latest.trialId()==event.trialId())latest=null;return "Trial "+event.trialId()+": "+event.failure();}
                var output=event.output();
                boolean current=output!=null && event.generation()==generation && event.firstInputIndex()>=minOutputIndex;
                if(current && output.reset())latest=null;
                if(current && !output.symbols().isEmpty()) {
                    var match=trials.trials().stream().filter(t->t.id()==event.trialId()).findFirst();
                    if(match.isPresent()){latest=new Observation(event.trialId(),match.get().plan().configuration(),output);latestParameters=match.get().plan().parameters();}
                }
                return "Trial "+event.trialId()+" "+output.family()+" "+output.status()+": "+output.symbols().size()+" tentative symbols; "+output.explanation();
            }
            @Override public Observation latestObservation() { return latest; }
            @Override public java.util.Map<String,Double> providerParameters() { return latest==null?java.util.Map.of():latestParameters; }
            @Override public String status() {
                var failures=trials.constructionFailures();
                return trials.trials().size()+" trials, dropped input blocks "+trials.droppedInputBlocks()+", results "+trials.droppedResults()
                        +(trials.decisionAxisDispersion().isEmpty()?"":"; PSK axis dispersion (tentative): "+trials.decisionAxisDispersion())
                        +(failures.isEmpty()?"":"; construction failed: "+failures.getFirst().reason());
            }
            @Override public void close() {trials.close();}
        };
    }
    @Override public Session createAssisted(long channelId,SignalDemodulatorFactory provider,
                                             SignalDemodulatorFactory.Configuration configuration,java.util.Map<String,Double> parameters) {
        return new AssistedLiveTrial(channelId,provider,configuration,parameters);
    }
}
