package eu.dariolucia.jsatdecode.inspector;
import eu.dariolucia.jsatdecode.api.analysis.SignalFeatureFactory;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class ActivitySummaryTest {
    @Test void showsTentativeActivityAndRespectsUnavailable() {
        var ms=List.of(new SignalFeatureFactory.Measurement("activity.possible_continuous",1,"flag",null,"fixture"),new SignalFeatureFactory.Measurement("activity.possible_fades",2,"count",null,"fixture"));
        var r=new SignalFeatureFactory.Result("jsatdecode.rf.activity","OBSERVED","",ms,List.of());
        var s=new SignalFeatureFactory.Snapshot(1,0,123,0,8192,4096,0,63,List.of(r));
        assertTrue(ActivitySummary.format(s).contains("possible continuously"));assertTrue(ActivitySummary.format(s).contains("2 possible fade"));
        assertTrue(ActivitySummary.format(null).contains("waiting"));
    }
}
