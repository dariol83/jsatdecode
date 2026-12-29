package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Family;
import eu.dariolucia.jsatdecode.api.analysis.SignalDemodulatorFactory.Symbol;

/** Hypothesis-relative axis dispersion; no carrier, timing or frame lock is implied. */
final class DecisionAxisQuality {
    private long axes; private double magnitude,energy;
    void add(Family family,Symbol symbol) {
        if(family!=Family.BPSK && family!=Family.QPSK && family!=Family.OQPSK)return;
        addAxis(symbol.i());
        if(family!=Family.BPSK)addAxis(symbol.q());
    }
    private void addAxis(double value) { axes++;magnitude+=Math.abs(value);energy+=value*value; }
    Double dispersion() {
        if(axes==0 || !Double.isFinite(magnitude) || !Double.isFinite(energy) || energy<1e-12)return null;
        return Math.sqrt(Math.max(0,1-(magnitude/axes)*(magnitude/energy)));
    }
}
