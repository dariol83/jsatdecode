"""Compare a Java channel export with an independent SciPy mixer/FIR calculation.

This opt-in qualification tool reads user-provided capture segments; Maven does
not invoke it and no external capture is required by the standard test suite.
"""

import argparse
import hashlib
import json
from pathlib import Path

import numpy as np
import scipy
from scipy import signal


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("capture", type=Path)
    parser.add_argument("export", type=Path)
    parser.add_argument("result", type=Path)
    parser.add_argument("start", type=int)
    parser.add_argument("count", type=int)
    parser.add_argument("offset_hz", type=float)
    parser.add_argument("bandwidth_hz", type=float)
    parser.add_argument("decimation", type=int)
    parser.add_argument("taps", type=int)
    args = parser.parse_args()
    sample_rate = 1_000_000.0  # Supplied by the user, not inferred from the filename.
    if args.start < 0 or not 1 <= args.count <= 1_000_000 or not 1 <= args.decimation <= 64:
        raise ValueError("Invalid bounded segment")
    raw = np.fromfile(args.capture, dtype="<i2", count=2 * args.count, offset=4 * args.start)
    if raw.size != 2 * args.count:
        raise ValueError("Capture segment is incomplete")
    iq = (raw[0::2].astype(np.float64) + 1j * raw[1::2].astype(np.float64)) / 32768.0
    index = np.arange(args.count, dtype=np.float64)
    mixed = iq * np.exp(-2j * np.pi * args.offset_hz * index / sample_rate)
    stop_hz = 0.9 * sample_rate / (2 * args.decimation)
    cutoff_hz = (args.bandwidth_hz / 2 + stop_hz) / 2
    coefficients = signal.firwin(args.taps, cutoff_hz, window="blackman", fs=sample_rate)
    reference = signal.lfilter(coefficients, [1.0], mixed)[::args.decimation]
    exported = np.fromfile(args.export, dtype="<f4")
    if exported.size != 2 * reference.size:
        raise ValueError("Unexpected exported IQ length")
    actual = exported[0::2].astype(np.float64) + 1j * exported[1::2].astype(np.float64)
    difference = actual - reference
    rms_reference = float(np.sqrt(np.mean(np.abs(reference) ** 2)))
    rms_error = float(np.sqrt(np.mean(np.abs(difference) ** 2)))
    max_error = float(np.max(np.abs(difference)))
    normalized_rms_error = rms_error / rms_reference if rms_reference else None
    passed = max_error <= 2e-7 and normalized_rms_error is not None and normalized_rms_error <= 1e-5
    result = {
        "capture": str(args.capture), "start_complex_sample": args.start, "input_samples": args.count,
        "segment_sha256": hashlib.sha256(raw.tobytes()).hexdigest(),
        "sample_rate_hz_user_reported": sample_rate, "offset_hz": args.offset_hz,
        "passband_hz": args.bandwidth_hz, "decimation": args.decimation, "taps": args.taps,
        "cutoff_hz": cutoff_hz, "startup_transient_outputs": (args.taps - 1 + args.decimation - 1) // args.decimation,
        "output_samples": int(actual.size), "export_sha256": hashlib.sha256(args.export.read_bytes()).hexdigest(),
        "reference": "SciPy firwin(Blackman) + complex exponential + lfilter",
        "numpy_version": np.__version__, "scipy_version": scipy.__version__,
        "max_complex_absolute_error": max_error, "rms_complex_error": rms_error,
        "rms_reference": rms_reference, "normalized_rms_error": normalized_rms_error,
        "max_absolute_error_limit": 2e-7, "normalized_rms_error_limit": 1e-5, "pass": passed,
    }
    args.result.write_text(json.dumps(result, indent=2) + "\n", encoding="utf-8")
    print(json.dumps(result, indent=2))
    if not passed:
        raise SystemExit(1)


if __name__ == "__main__":
    main()
