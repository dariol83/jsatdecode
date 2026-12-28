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
            private final AutomaticDemodulationTrials trials = new AutomaticDemodulationTrials(channelId, providers, 750);
            @Override public void update(SignalFeatureFactory.Snapshot evidence) { trials.update(evidence); }
            @Override public boolean offer(ChannelData data) { return trials.offer(data); }
            @Override public String poll() {
                var event=trials.poll(); if(event==null)return null;
                if(event.failure()!=null)return "Trial "+event.trialId()+": "+event.failure();
                var output=event.output();
                return "Trial "+event.trialId()+" "+output.family()+" "+output.status()+": "+output.symbols().size()+" tentative symbols; "+output.explanation();
            }
            @Override public String status() {
                var failures=trials.constructionFailures();
                return trials.trials().size()+" trials, dropped input blocks "+trials.droppedInputBlocks()+", results "+trials.droppedResults()
                        +(failures.isEmpty()?"":"; construction failed: "+failures.getFirst().reason());
            }
            @Override public void close() {trials.close();}
        };
    }
}
