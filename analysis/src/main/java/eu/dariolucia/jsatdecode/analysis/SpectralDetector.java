package eu.dariolucia.jsatdecode.analysis;

import eu.dariolucia.jsatdecode.api.analysis.SignalScannerFactory.FrequencyMask;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Thread-confined detector of contiguous above-local-median spectral regions.
 * Its results describe spectral energy, not modulation or transmitter identity.
 */
public final class SpectralDetector {
    private final int referenceBins, guardBins, minBins, maxCandidates;
    private final double ratio;
    private final List<FrequencyMask> masks;

    /**
     * Configures a two-sided guarded local-median detector. Reference windows
     * are clipped at the FFT edges; no frequency wraparound is assumed.
     * @param referenceBins reference bins on each side, in [4,128]
     * @param guardBins bins excluded on each side, in [0,128]
     * @param thresholdDb threshold above median in dB, in (0,100]
     * @param minBins minimum contiguous threshold extent, in [1,1024]
     * @param maxCandidates maximum returned regions, in [1,1024]
     */
    public SpectralDetector(int referenceBins, int guardBins, double thresholdDb, int minBins, int maxCandidates) {
        this(referenceBins, guardBins, thresholdDb, minBins, maxCandidates, List.of());
    }

    /** Creates a detector that excludes user-marked intervals from noise references. */
    public SpectralDetector(int referenceBins, int guardBins, double thresholdDb, int minBins, int maxCandidates,
                            List<FrequencyMask> masks) {
        if (referenceBins < 4 || referenceBins > 128 || guardBins < 0 || guardBins > 128
                || !Double.isFinite(thresholdDb) || thresholdDb <= 0 || thresholdDb > 100
                || minBins < 1 || minBins > 1024 || maxCandidates < 1 || maxCandidates > 1024)
            throw new IllegalArgumentException("Invalid detector parameters");
        this.referenceBins = referenceBins;
        this.guardBins = guardBins;
        this.minBins = minBins;
        this.maxCandidates = maxCandidates;
        this.ratio = Math.pow(10, thresholdDb / 10);
        this.masks = List.copyOf(masks);
        if (this.masks.size() > 16) throw new IllegalArgumentException("Too many frequency masks");
    }

    /**
     * Detects regions in a single linear-power spectrum; no averaging or
     * persistence is performed. Zero or insufficient reference power is
     * marked unreliable rather than converted to an infinite signal-to-noise
     * ratio. A local median more than four times the unmasked global median is
     * also flagged as potentially contaminated; it is still used for detection
     * but not for noise-relative measurements. This heuristic can flag coloured
     * noise and cannot detect a signal occupying the entire spectrum. The immutable
     * list is sorted by excess power and capped by the configured limit.
     * @param spectrum immutable FFT-shifted periodogram
     * @return bounded observations and unreliable-bin count
     */
    public Detection detect(PowerSpectrum.Result spectrum) {
        Objects.requireNonNull(spectrum);
        int size = spectrum.size();
        double[] reference = new double[referenceBins * 2];
        double[] excess = new double[size];
        double[] localMedian = new double[size];
        boolean[] active = new boolean[size];
        boolean[] excluded = new boolean[size];
        for (int bin = 0; bin < size; bin++) {
            double frequency = spectrum.frequencyOffset(bin);
            for (var mask : masks) if (frequency >= mask.lowerHz() && frequency <= mask.upperHz()) {
                excluded[bin] = true;
                break;
            }
        }
        double[] globalValues = new double[size];
        int globalCount = 0;
        for (int i = 0; i < size; i++) if (!excluded[i]) globalValues[globalCount++] = spectrum.density(i);
        boolean coarseReferenceUnreliable = globalCount < Math.max(referenceBins, size / 4);
        double globalMedian = coarseReferenceUnreliable ? Double.NaN : median(globalValues, globalCount);
        if (!(globalMedian > 0) || !Double.isFinite(globalMedian)) coarseReferenceUnreliable = true;
        boolean[] suspectReference = new boolean[size];
        java.util.BitSet unreliableMask = new java.util.BitSet(size);
        int unreliable = 0;
        for (int bin = 0; bin < size; bin++) {
            int count = 0;
            for (int distance = guardBins + 1; distance <= guardBins + referenceBins; distance++) {
                if (bin - distance >= 0 && !excluded[bin - distance]) reference[count++] = spectrum.density(bin - distance);
                if (bin + distance < size && !excluded[bin + distance]) reference[count++] = spectrum.density(bin + distance);
            }
            if (count < referenceBins) { unreliable++; unreliableMask.set(bin); continue; }
            double median = median(reference, count);
            double value = spectrum.density(bin);
            if (!(median > 0) || !Double.isFinite(median) || !Double.isFinite(value)) { unreliable++; unreliableMask.set(bin); continue; }
            // A locally elevated baseline may contain broad signal power or
            // coloured interference. Retain the candidate, but suppress its
            // noise-relative measurements instead of presenting a biased SNR.
            if (coarseReferenceUnreliable || median > 4 * globalMedian) {
                suspectReference[bin] = true;
                unreliable++;
                unreliableMask.set(bin);
            }
            localMedian[bin] = median;
            if (value > median * ratio) {
                active[bin] = true;
                excess[bin] = value - median;
            }
        }
        List<Region> regions = new ArrayList<>();
        int total = 0;
        double spacing = spectrum.sampleRate() / size;
        for (int start = 0; start < size;) {
            if (!active[start]) { start++; continue; }
            int end = start;
            double weight = 0, weightedOffset = 0, peak = -1, referencePower = 0;
            int peakBin = start;
            boolean suspect = false;
            while (end < size && active[end]) {
                weight += excess[end];
                referencePower += localMedian[end];
                suspect |= suspectReference[end];
                weightedOffset += excess[end] * spectrum.frequencyOffset(end);
                if (spectrum.density(end) > peak) { peak = spectrum.density(end); peakBin = end; }
                end++;
            }
            if (end - start >= minBins) {
                total++;
                Region region = new Region(weightedOffset / weight, spectrum.frequencyOffset(peakBin),
                        (end - start) * spacing, weight * spacing, start, end - 1,
                        start == 0 || end == size, Method.LOCAL_MEDIAN,
                        suspect ? null : ratioDb(peak, localMedian[peakBin]), suspect ? null : ratioDb(weight, referencePower),
                        multiplePeaks(spectrum, start, end));
                keepStrongest(regions, region, maxCandidates);
            }
            start = end;
        }
        // A broad signal can occupy its local reference. Compare overlapping
        // 16-bin groups, eight bins apart, to the global median. Overlap avoids
        // losing short bands centred on a group boundary. A mean, even with its strongest
        // bin removed, can mistake a windowed tone's several leakage bins for
        // broadband energy when that tone straddles two groups.
        if (Double.isFinite(globalMedian) && globalMedian > 0) {
            int groups = (size - 16) / 8 + 1;
            boolean[] elevated = new boolean[groups];
            double[] groupValues = new double[16];
            double[] edgeValues = new double[5];
            for (int group = 0; group < groups; group++) {
                for (int bin = group * 8; bin < group * 8 + 16; bin++) {
                    groupValues[bin - group * 8] = spectrum.density(bin);
                }
                double groupMedian = median(groupValues, 16);
                elevated[group] = Double.isFinite(groupMedian) && groupMedian > globalMedian * 4;
            }
            for (int group = 0; group < groups;) {
                if (!elevated[group]) { group++; continue; }
                int first = group;
                while (group < groups && elevated[group]) group++;
                if (group - first < 2) continue;
                int start = first * 8, end = (group - 1) * 8 + 16, peakBin = start;
                int coarseStart = start, coarseEnd = end;
                // Refine the coarse group extent with a short local median.
                // Group boundaries alone can omit half-filled edge groups.
                while (start < end && !coarseEdgeElevated(spectrum, start, globalMedian, edgeValues)) start++;
                while (end > start && !coarseEdgeElevated(spectrum, end - 1, globalMedian, edgeValues)) end--;
                if (start == end) continue;
                // Only an adjacent partial group can be restored. A fixed cap
                // also bounds work when many broad candidates are present.
                int lowerLimit = Math.max(0, first * 8 - 16), upperLimit = Math.min(size, (group - 1) * 8 + 32);
                while (start > lowerLimit && coarseEdgeElevated(spectrum, start - 1, globalMedian, edgeValues)) start--;
                while (end < upperLimit && coarseEdgeElevated(spectrum, end, globalMedian, edgeValues)) end++;
                peakBin = start;
                if (end - start < minBins) continue;
                double weight = 0, centroidWeight = 0, weightedOffset = 0, peak = -1;
                for (int bin = start; bin < end; bin++) {
                    double value = spectrum.density(bin), contribution = Math.max(0, value - globalMedian);
                    weight += contribution;
                    if (value > peak) { peak = value; peakBin = bin; }
                }
                // Include the detected core when estimating the centroid: a
                // noisy edge refinement can trim valid energy from that core.
                // Keep reported power and peak confined to the refined extent.
                for (int bin = Math.min(start, coarseStart); bin < Math.max(end, coarseEnd); bin++) {
                    double contribution = Math.max(0, spectrum.density(bin) - globalMedian);
                    centroidWeight += contribution;
                    weightedOffset += contribution * spectrum.frequencyOffset(bin);
                }
                if (weight > 0 && centroidWeight > 0 && Double.isFinite(weightedOffset)) {
                    double center = Math.max(spectrum.frequencyOffset(start),
                            Math.min(spectrum.frequencyOffset(end - 1), weightedOffset / centroidWeight));
                    total++;
                    keepStrongest(regions, new Region(center, spectrum.frequencyOffset(peakBin),
                            (end - start) * spacing, weight * spacing, start, end - 1,
                            start == 0 || end == size, Method.GLOBAL_COARSE), maxCandidates);
                }
            }
        }
        regions.sort(Comparator.comparingDouble(Region::excessPower).reversed().thenComparingDouble(Region::centerOffsetHz));
        return new Detection(regions, unreliable, total, coarseReferenceUnreliable, unreliableMask);
    }

    private static void keepStrongest(List<Region> regions, Region region, int maximum) {
        if (regions.size() < maximum) { regions.add(region); return; }
        int weakest = 0;
        for (int i = 1; i < regions.size(); i++)
            if (regions.get(i).excessPower() < regions.get(weakest).excessPower()) weakest = i;
        if (region.excessPower() > regions.get(weakest).excessPower()) regions.set(weakest, region);
    }

    private static boolean coarseEdgeElevated(PowerSpectrum.Result spectrum, int center, double globalMedian, double[] values) {
        int count = 0;
        for (int bin = Math.max(0, center - 2); bin <= Math.min(spectrum.size() - 1, center + 2); bin++)
            values[count++] = spectrum.density(bin);
        double value = median(values, count);
        return Double.isFinite(value) && value > 6 * globalMedian;
    }

    private static Double ratioDb(double numerator, double denominator) {
        if (!(numerator > 0) || !(denominator > 0) || !Double.isFinite(numerator) || !Double.isFinite(denominator)) return null;
        double result = 10 * (Math.log10(numerator) - Math.log10(denominator));
        return Double.isFinite(result) ? result : null;
    }

    /* Two distinct interior maxima with a separating lower bin. This does not
       assert that either maximum represents a separate transmitter. */
    private static boolean multiplePeaks(PowerSpectrum.Result spectrum, int start, int end) {
        int maxima = 0;
        for (int i = start; i < end; i++) {
            double value = spectrum.density(i);
            boolean left = i == start || value > spectrum.density(i - 1);
            boolean right = i == end - 1 || value > spectrum.density(i + 1);
            if (left && right && ++maxima >= 2) return true;
        }
        return false;
    }

    /* Select the middle element without fully sorting every neighbourhood.
       Double.compare preserves the JDK sort ordering for non-finite inputs. */
    static double median(double[] values, int count) {
        int target = count / 2, left = 0, right = count - 1;
        while (left < right) {
            double pivot = values[(left + right) >>> 1];
            int i = left, j = right;
            while (i <= j) {
                while (Double.compare(values[i], pivot) < 0) i++;
                while (Double.compare(values[j], pivot) > 0) j--;
                if (i <= j) {
                    double temporary = values[i]; values[i++] = values[j]; values[j--] = temporary;
                }
            }
            if (target <= j) right = j;
            else if (target >= i) left = i;
            else break;
        }
        double upper = values[target];
        if (count % 2 != 0) return upper;
        double lower = values[0];
        for (int i = 1; i < target; i++) if (Double.compare(values[i], lower) > 0) lower = values[i];
        return (lower + upper) / 2;
    }

    /** Detection reference; GLOBAL_COARSE is vulnerable to occupied or coloured spectra. */
    public enum Method { LOCAL_MEDIAN, GLOBAL_COARSE }

    /** A threshold extent; its bandwidth is not necessarily occupied bandwidth. */
    public record Region(double centerOffsetHz, double peakOffsetHz, double thresholdWidthHz,
                         double excessPower, int firstBin, int lastBin, boolean touchesEdge, Method method,
                         Double peakToLocalMedianDb, Double excessToLocalMedianDb, boolean possibleMultiplePeaks) {
        /** Validates finite measurements and an ordered nonnegative bin range. */
        public Region {
            Objects.requireNonNull(method);
            if (!Double.isFinite(centerOffsetHz) || !Double.isFinite(peakOffsetHz)
                    || !Double.isFinite(thresholdWidthHz) || thresholdWidthHz <= 0
                    || !Double.isFinite(excessPower) || excessPower <= 0 || firstBin < 0 || lastBin < firstBin
                    || peakToLocalMedianDb != null && !Double.isFinite(peakToLocalMedianDb)
                    || excessToLocalMedianDb != null && !Double.isFinite(excessToLocalMedianDb))
                throw new IllegalArgumentException("Invalid spectral region");
        }
        /** Creates a region without optional local-reference measurements. */
        public Region(double centerOffsetHz, double peakOffsetHz, double thresholdWidthHz,
                      double excessPower, int firstBin, int lastBin, boolean touchesEdge, Method method) {
            this(centerOffsetHz, peakOffsetHz, thresholdWidthHz, excessPower, firstBin, lastBin, touchesEdge, method, null, null, false);
        }
        /** Creates a region without an unresolved-peak indication. */
        public Region(double centerOffsetHz, double peakOffsetHz, double thresholdWidthHz, double excessPower,
                      int firstBin, int lastBin, boolean touchesEdge, Method method, Double peakToLocalMedianDb, Double excessToLocalMedianDb) {
            this(centerOffsetHz, peakOffsetHz, thresholdWidthHz, excessPower, firstBin, lastBin, touchesEdge, method, peakToLocalMedianDb, excessToLocalMedianDb, false);
        }
    }

    /** Result with pre-cap region count and number of bins lacking a valid reference. */
    public record Detection(List<Region> regions, int unreliableBins, int totalRegions, boolean coarseReferenceUnreliable,
                            java.util.BitSet unreliableBinMask) {
        /** Defensively copies the bounded observations. */
        public Detection {
            regions = List.copyOf(regions);
            if (regions.size() > 1024 || unreliableBins < 0 || totalRegions < regions.size())
                throw new IllegalArgumentException("Invalid detection counts");
            if (unreliableBinMask != null) {
                unreliableBinMask = (java.util.BitSet) unreliableBinMask.clone();
                if (unreliableBinMask.cardinality() != unreliableBins || unreliableBinMask.length() > 131072)
                    throw new IllegalArgumentException("Invalid unreliable-bin mask");
            }
        }
        /** Returns a copy; null means that only the aggregate count is known. */
        @Override public java.util.BitSet unreliableBinMask() {
            return unreliableBinMask == null ? null : (java.util.BitSet) unreliableBinMask.clone();
        }
        /** Whether the given half-open bin interval contains unreliable references. */
        public boolean unreliableIn(int first, int end) {
            if (first < 0 || end < first) throw new IllegalArgumentException("Invalid bin interval");
            if (unreliableBinMask == null) return unreliableBins != 0;
            int next = unreliableBinMask.nextSetBit(first);
            return next >= 0 && next < end;
        }
        /** Creates a detection without per-bin quality information. */
        public Detection(List<Region> regions, int unreliableBins, int totalRegions, boolean coarseReferenceUnreliable) {
            this(regions, unreliableBins, totalRegions, coarseReferenceUnreliable, null);
        }
        /** Creates a detection without a coarse-reference warning. */
        public Detection(List<Region> regions, int unreliableBins, int totalRegions) {
            this(regions, unreliableBins, totalRegions, false);
        }
    }
}
