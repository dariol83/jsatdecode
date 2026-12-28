package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;

/** Runs an independent bounded trial over the most recent retained channel samples. */
final class AssistedSnapshotTrial {
    private AssistedSnapshotTrial() { }
    static SignalDemodulatorFactory.Output run(SignalDemodulatorFactory factory,SignalDemodulatorFactory.Configuration configuration,ChannelData data) {
        return run(factory,configuration,data,java.util.Map.of());
    }
    static SignalDemodulatorFactory.Output run(SignalDemodulatorFactory factory,SignalDemodulatorFactory.Configuration configuration,ChannelData data,java.util.Map<String,Double> parameters) {
        parameters=java.util.Map.copyOf(parameters);
        int start=Math.max(0,data.size()-65536),n=data.size()-start;float[] iq=new float[n*2];
        for(int i=0;i<n;i++){iq[2*i]=data.i(start+i);iq[2*i+1]=data.q(start+i);}
        long first=Math.addExact(data.firstInputIndex(),Math.multiplyExact((long)start,data.decimation()));
        long time=Math.addExact(data.timestampNanos(),Math.round(start*1e9/data.sampleRate()));
        var tail=new ChannelData(iq,first,time,data.generation(),data.sampleRate(),data.decimation(),data.delayInputSamples(),Math.max(0,data.transientSamples()-start));
        try(var trial=factory.create(configuration,parameters)){return trial.accept(tail);}
    }
}
