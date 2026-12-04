package eu.dariolucia.jsatdecode.dsp.fft;

/** Domain in which spectrum exponential averaging is performed. */
public enum SpectrumAveragingDomain {
    /** Average linear power before conversion to dB. */
    LINEAR_POWER,
    /** Convert each power observation to dB before averaging. */
    DB_POWER
}
