package example.consumer;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;
import eu.dariolucia.jsatdecode.api.source.ComplexSampleBlock;
import java.util.ServiceLoader;

/** Minimal headless consumer of an independently installed scanner provider. */
public final class Main {
    private Main() { }

    public static void main(String[] args) {
        var factory = ServiceLoader.load(SignalScannerFactory.class).stream().map(ServiceLoader.Provider::get)
                .filter(provider -> provider.descriptor().id().equals("example.metadata")).findFirst().orElseThrow();
        try (var session = factory.open(8000)) {
            var input = new ComplexSampleBlock(new float[]{0, 0}, 1, 19, 123, 8000);
            if (!session.offer(input) || session.latest() == null || session.latest().firstSample() != 19
                    || session.latest().unreliableBins() != 1 || !session.latest().candidates().isEmpty())
                throw new AssertionError("Independent scanner observation failed");
            session.setScanning(false);
            if (session.latest() != null || session.offer(input)) throw new AssertionError("Scanner stop failed");
        }
        System.out.println("Independent scanner provider passed");
    }
}
