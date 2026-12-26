package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Fixed diagnostic matrix preregistered in qualification/signal-analysis. */
class PhaseTwoClassMatrixTest {
    private static final String[] FAMILIES={"BPSK","QPSK","8PSK","OQPSK","OOK","16-QAM","2-FSK","4-FSK"};
    private static final int[] SNRS={30,12,3};
    private static final int N=8192, FS=8192, SPS=16;

    @Test void reportFixedSyntheticClassMatrixWithoutClaimingValidation() throws Exception {
        var csv=new StringBuilder("family,snr_db,first_compatible_rank,exact_present,envelope_cv,power2_fraction,power4_fraction,power8_fraction,ordered_hypotheses\n");
        for(int family=0;family<FAMILIES.length;family++) for(int snrIndex=0;snrIndex<SNRS.length;snrIndex++) {
            float[] iq=generate(family,SNRS[snrIndex],new Random(20261226L+family*100+snrIndex));
            var request=new SignalScannerFactory.ChannelRequest(0,3000,1,127,N);
            var input=new SignalFeatureFactory.Input(1,request,new SignalScannerFactory.ChannelData(iq,0,0,0,FS,1,63,0));
            var results=List.of(new SpectralFeatureFactory().create().analyse(input),
                    new ModulationFeatureFactory().create().analyse(input),new PowerLineFeatureFactory().create().analyse(input),
                    new QualityFeatureFactory().create().analyse(input));
            var result=((SignalFeatureFactory.FusionAnalyser)new HypothesisFeatureFactory().create()).combine(results);
            assertNotEquals("VALIDATED",result.status());
            assertTrue(result.hypotheses().stream().noneMatch(h->h.status().equals("VALIDATED")));
            int compatible=0; boolean exact=false; var names=new ArrayList<String>();
            for(int i=0;i<result.hypotheses().size();i++) {
                String label=result.hypotheses().get(i).family(); names.add(label);
                if(compatible==0 && compatible(FAMILIES[family],label))compatible=i+1;
                if(FAMILIES[family].equals(label))exact=true;
            }
            if(SNRS[snrIndex]==30)
                assertEquals(1,compatible,FAMILIES[family]+" high-SNR coarse-family regression: "+names);
            csv.append(FAMILIES[family]).append(',').append(SNRS[snrIndex]).append(',').append(compatible).append(',')
                    .append(exact).append(',').append(value(results,"envelope.coefficient_of_variation")).append(',')
                    .append(value(results,"power2.peak_fraction")).append(',').append(value(results,"power4.peak_fraction")).append(',')
                    .append(value(results,"power8.peak_fraction")).append(",\"")
                    .append(String.join(" | ",names).replace("\"","\"\"")).append("\"\n");
        }
        Path output=Path.of("target","phase2-class-matrix.csv");Files.createDirectories(output.getParent());Files.writeString(output,csv);
        assertEquals(1+FAMILIES.length*SNRS.length,csv.toString().lines().count());
    }

    private static String value(List<SignalFeatureFactory.Result> results,String id) {
        return results.stream().flatMap(r->r.measurements().stream()).filter(m->m.id().equals(id))
                .map(m->Double.toString(m.value())).findFirst().orElse("");
    }

    private static boolean compatible(String actual,String label) {
        if(actual.equals(label))return true;
        return switch(actual) {
            case "QPSK","OQPSK" -> label.contains("QPSK/OQPSK") || label.equals("PSK family");
            case "BPSK","8PSK" -> label.equals("PSK family");
            case "OOK" -> label.contains("OOK");
            case "16-QAM" -> label.contains("QAM");
            case "2-FSK","4-FSK" -> label.contains("FSK");
            default -> false;
        };
    }

    private static float[] generate(int family,int snr,Random random) {
        int symbols=N/SPS+2; int[] a=new int[symbols],b=new int[symbols];
        for(int i=0;i<symbols;i++){a[i]=random.nextInt(8);b[i]=random.nextInt(8);}
        float[] iq=new float[N*2]; double phase=0,power=0;
        for(int i=0;i<N;i++) {
            int symbol=i/SPS, delayed=Math.max(0,i-SPS/2)/SPS; double in=0,quad=0;
            switch(family) {
                case 0 -> in=(a[symbol]&1)==0?1:-1;
                case 1 -> {in=(a[symbol]&1)==0?Math.sqrt(.5):-Math.sqrt(.5);quad=(a[symbol]&2)==0?Math.sqrt(.5):-Math.sqrt(.5);}
                case 2 -> {double p=2*Math.PI*a[symbol]/8;in=Math.cos(p);quad=Math.sin(p);}
                case 3 -> {in=(a[symbol]&1)==0?Math.sqrt(.5):-Math.sqrt(.5);quad=(b[delayed]&1)==0?Math.sqrt(.5):-Math.sqrt(.5);}
                case 4 -> in=(a[symbol]&1)==0?1:0;
                case 5 -> {in=(2*(a[symbol]&3)-3)/Math.sqrt(10);quad=(2*(b[symbol]&3)-3)/Math.sqrt(10);}
                case 6,7 -> {
                    double f=family==6 ? ((a[symbol]&1)==0?256:-256) : (2*(a[symbol]&3)-3)*128;
                    phase+=2*Math.PI*f/FS;in=Math.cos(phase);quad=Math.sin(phase);
                }
                default -> throw new IllegalArgumentException();
            }
            double carrier=2*Math.PI*90*i/FS,c=Math.cos(carrier),s=Math.sin(carrier);
            iq[2*i]=(float)(in*c-quad*s);iq[2*i+1]=(float)(in*s+quad*c);
            power+=in*in+quad*quad;
        }
        double sigma=Math.sqrt(power/N/Math.pow(10,snr/10.0)/2);
        for(int i=0;i<iq.length;i++)iq[i]+=(float)(sigma*random.nextGaussian());
        return iq;
    }
}
