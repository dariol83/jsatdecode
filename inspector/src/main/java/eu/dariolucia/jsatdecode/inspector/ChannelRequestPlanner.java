package eu.dariolucia.jsatdecode.inspector;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory;

/** Derives bounded channel settings from a user-selected passband. */
final class ChannelRequestPlanner {
    private ChannelRequestPlanner() { }

    static SignalScannerFactory.ChannelRequest plan(double rate, double offset, double bandwidth) {
        if (!Double.isFinite(rate) || rate <= 0 || !Double.isFinite(offset) || !Double.isFinite(bandwidth) || bandwidth <= 0)
            throw new IllegalArgumentException("Invalid channel parameters");
        int factor = 1;
        while (factor < 64 && rate / (factor * 2.0) >= 2.5 * bandwidth) factor *= 2;
        double pass = bandwidth / 2, stop = 0.9 * rate / (2 * factor);
        if (pass >= stop || Math.abs(offset) + stop >= rate / 2)
            throw new IllegalArgumentException("Channel and transition must fit the input span");
        long taps = Math.max(31, (long) Math.ceil(8 * rate / (stop - pass)));
        if (taps % 2 == 0) taps++;
        if (taps > 4095) throw new IllegalArgumentException("Requested passband needs more than 4095 FIR taps");
        int history = (int) Math.min(131072, Math.max(1024, Math.ceil(2 * rate / factor)));
        return new SignalScannerFactory.ChannelRequest(offset, bandwidth, factor, (int) taps, history);
    }
}
