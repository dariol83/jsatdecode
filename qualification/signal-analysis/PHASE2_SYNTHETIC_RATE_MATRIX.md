# Phase 2 synthetic rate matrix — preregistration

This fixed reference matrix is declared before implementing or running its
fixture. It is an initial rectangular-pulse subset of P2-G03, not the complete
rate qualification.

- Signal families BPSK and OOK; independent uniformly random symbols from seed
  `40100 + 100 * familyIndex + rateIndex`; 8192 samples at 8192 samples/s;
  rates 256, 512 and 1024 symbols/s; carrier offset 73 Hz; independent Gaussian
  noise with I/Q standard deviation 0.01 relative to unit symbol amplitude.
- The analyser search interval is 100–1500 Hz. The true rate must appear in
  the first three **observed** nonlinear spectral candidates of the appropriate
  family within max(1% of rate, 1 Hz), excluding derived half/double labels.
- Generate the same input through whole-window and 73-sample chunk assembly;
  results must be identical. This checks input assembly and deterministic
  numerical processing, not streaming-channel partition invariance.
- A noiseless CW at 73 Hz is a negative case: no rate candidate should be
  produced from the carrier alone.
- This matrix does not cover raised-cosine shaping, low SNR, burst windows,
  drift, near-Nyquist rates or true asynchronous streaming partition behavior.
  Those remain open even if this subset passes.
