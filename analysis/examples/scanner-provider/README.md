# Independent scanner provider example

This example depends only on the public JSatDecode API. It publishes input
metadata and deliberately performs **no signal detection**; the nonzero
unreliable-bin count makes its empty candidate list an unavailable result, not
evidence that the spectrum contains no signal. It holds no source leases or IQ
samples. It demonstrates a provider descriptor, session lifecycle, stale-result
invalidation, a headless consumer, JPMS `provides`/`uses`, and classpath service
metadata. It is not included as an active provider in the application runtime.

`deployment` tests compile the provider and consumer independently against the
packaged API, create a provider JAR, and exercise both the module path and the
classpath. A real provider must implement its own bounded processing and
quality reporting; do not treat this example as a detector.
