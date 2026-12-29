package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.AutomaticTrialFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.ChannelData;

/** Management-thread adapter from rolling history to non-overlapping trial blocks. */
final class LiveAutomaticTrials implements AutoCloseable {
    private final long channelId; private final AutomaticTrialFactory.Session session;
    private long generation=-1, cursor=-1, evidenceIndex=-1, missing; private int decimation,delay; private double rate;
    private boolean matchingEvidence;
    private String latest="Waiting for RF evidence";
    LiveAutomaticTrials(long channelId,AutomaticTrialFactory.Session session){this.channelId=channelId;this.session=session;}
    long channelId(){return channelId;}
    boolean assisted(){return session.assisted();}
    boolean requiresEvidence(){return session.requiresEvidence();}
    void invalidateEvidence(){matchingEvidence=false;}
    java.util.Map<String,Double> parameters(){return java.util.Map.copyOf(session.providerParameters());}
    AutomaticTrialFactory.Observation observation(){return matchingEvidence?session.latestObservation():null;}
    String advance(ChannelData data,SignalFeatureFactory.Snapshot evidence){
        matchingEvidence=!session.requiresEvidence() || evidence!=null && evidence.channelId()==channelId && evidence.generation()==data.generation() && evidence.sampleRate()==data.sampleRate();
        if(!matchingEvidence)return "Waiting for matching RF evidence";
        if(generation!=data.generation() || decimation!=data.decimation() || delay!=data.delayInputSamples() || rate!=data.sampleRate()){
            if(generation!=data.generation())evidenceIndex=-1;
            generation=data.generation();decimation=data.decimation();delay=data.delayInputSamples();rate=data.sampleRate();cursor=-1;
        }
        if(session.requiresEvidence() && evidence.firstInputIndex()>evidenceIndex){session.update(evidence);evidenceIndex=evidence.firstInputIndex();}
        long start=data.firstInputIndex(),end=Math.addExact(start,Math.multiplyExact((long)data.size(),data.decimation()));
        if(cursor<0)cursor=Math.max(start,end-Math.min(data.size(),65536L)*decimation);
        if(cursor<start){missing+=Math.max(0,(start-cursor)/decimation);cursor=start;}
        if(cursor>end)return session.status()+"; waiting for history to catch up";
        if((cursor-start)%decimation!=0)throw new IllegalStateException("Channel history sample alignment changed");
        long pending=(end-cursor)/decimation;
        if(pending>65536){long skipped=pending-65536;missing+=skipped;cursor+=skipped*decimation;pending=65536;}
        if(pending>0){
            int from=(int)((cursor-start)/decimation), n=(int)pending; float[] iq=new float[n*2];
            for(int i=0;i<n;i++){iq[2*i]=data.i(from+i);iq[2*i+1]=data.q(from+i);}
            long time=data.timestampNanos()+Math.round(from*1_000_000_000.0/data.sampleRate());
            var block=new ChannelData(iq,cursor,time,data.generation(),data.sampleRate(),data.decimation(),data.delayInputSamples(),Math.max(0,data.transientSamples()-from));
            if(!session.offer(block))latest="Input block dropped by trial runner";
            cursor=end;
        }
        return refresh();
    }
    String refresh(){
        for(int i=0;i<4;i++){var result=session.poll();if(result==null)break;latest=result;}
        String text=session.status()+"; history samples missed "+missing+"\n"+latest;
        return text.length()>512?text.substring(0,512)+"…":text;
    }
    @Override public void close(){session.close();}
}
