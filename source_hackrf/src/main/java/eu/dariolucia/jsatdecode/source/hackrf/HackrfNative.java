package eu.dariolucia.jsatdecode.source.hackrf;

import eu.dariolucia.jsatdecode.api.source.SourceException;

import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static java.lang.foreign.ValueLayout.*;

/** Minimal receive-only libhackrf C ABI binding. Never called from the USB callback. */
final class HackrfNative implements AutoCloseable {
    // libhackrf initialization and exit have process-global state. Reject a second
    // session instead of racing another device's global lifetime.
    private static final AtomicBoolean ACTIVE = new AtomicBoolean();
    private final Arena arena = Arena.ofShared();
    private final Map<String, MethodHandle> functions = new HashMap<>();
    private MemorySegment device = MemorySegment.NULL;
    private boolean reserved, initialized, started, closed;

    void open(HackrfSettings settings) {
        if (!ACTIVE.compareAndSet(false, true)) throw new SourceException("Only one HackRF source per JVM is supported");
        reserved = true;
        SymbolLookup symbols = load(settings.library());
        Linker linker = Linker.nativeLinker();
        bind(linker, symbols, "hackrf_init");
        bind(linker, symbols, "hackrf_exit");
        bind(linker, symbols, "hackrf_open_by_serial", ADDRESS, ADDRESS);
        bind(linker, symbols, "hackrf_close", ADDRESS);
        bind(linker, symbols, "hackrf_start_rx", ADDRESS, ADDRESS, ADDRESS);
        bind(linker, symbols, "hackrf_stop_rx", ADDRESS);
        bind(linker, symbols, "hackrf_is_streaming", ADDRESS);
        bind(linker, symbols, "hackrf_set_freq", ADDRESS, JAVA_LONG);
        bind(linker, symbols, "hackrf_set_sample_rate", ADDRESS, JAVA_DOUBLE);
        bind(linker, symbols, "hackrf_set_baseband_filter_bandwidth", ADDRESS, JAVA_INT);
        bind(linker, symbols, "hackrf_set_lna_gain", ADDRESS, JAVA_INT);
        bind(linker, symbols, "hackrf_set_vga_gain", ADDRESS, JAVA_INT);
        bind(linker, symbols, "hackrf_set_amp_enable", ADDRESS, JAVA_BYTE);
        bind(linker, symbols, "hackrf_set_antenna_enable", ADDRESS, JAVA_BYTE);
        check("hackrf_init");
        initialized = true;
        try (Arena temporary = Arena.ofConfined()) {
            MemorySegment out = temporary.allocate(ADDRESS);
            MemorySegment serial = MemorySegment.NULL;
            if (!settings.serial().isEmpty()) {
                byte[] bytes = settings.serial().getBytes(StandardCharsets.UTF_8);
                serial = temporary.allocate(bytes.length + 1L);
                MemorySegment.copy(MemorySegment.ofArray(bytes), 0, serial, 0, bytes.length);
            }
            check("hackrf_open_by_serial", serial, out);
            device = out.get(ADDRESS, 0);
            if (device.equals(MemorySegment.NULL)) throw new SourceException("libhackrf returned a null device");
        }
    }

    private SymbolLookup load(String configured) {
        if (!configured.isEmpty()) {
            Path path = Path.of(configured);
            if (!path.isAbsolute()) throw new SourceException("source.library must be an absolute path");
            try { return SymbolLookup.libraryLookup(path, arena); }
            catch (RuntimeException e) { throw new SourceException("Cannot load libhackrf from " + path, e); }
        }
        String os = System.getProperty("os.name").toLowerCase(Locale.ROOT);
        String[] names = os.contains("win") ? new String[]{"hackrf.dll", "libhackrf.dll"} :
                os.contains("mac") ? new String[]{"libhackrf.0.dylib", "libhackrf.dylib"} :
                        new String[]{"libhackrf.so.0", "libhackrf.so"};
        SourceException failure = new SourceException("Cannot load libhackrf; install the native library and USB driver, or set source.library");
        for (String name : names) {
            try { return SymbolLookup.libraryLookup(name, arena); }
            catch (IllegalArgumentException e) { failure.addSuppressed(e); }
        }
        throw failure;
    }

    private void bind(Linker linker, SymbolLookup symbols, String name, MemoryLayout... args) {
        MemorySegment symbol = symbols.find(name).orElseThrow(() -> new SourceException("libhackrf missing symbol " + name));
        functions.put(name, linker.downcallHandle(symbol, FunctionDescriptor.of(JAVA_INT, args)));
    }

    private int call(String name, Object... args) {
        try { return (int) functions.get(name).invokeWithArguments(args); }
        catch (Throwable e) { throw new SourceException("Native call failed: " + name, e); }
    }
    private void check(String name, Object... args) {
        int result = call(name, args);
        if (result != 0) throw new SourceException(name + " failed (libhackrf error " + result + ")");
    }

    void configure(HackrfSettings s) {
        bias(false); // explicit safe baseline, even if a previous application left power on
        amp(false);
        check("hackrf_set_sample_rate", device, (double) s.sampleRate());
        if (s.bandwidth() != 0) check("hackrf_set_baseband_filter_bandwidth", device, s.bandwidth());
        frequency(s.frequency());
        lna(s.lnaGain());
        vga(s.vgaGain());
        amp(s.amp());
        bias(s.biasTee());
    }
    void frequency(long value) { check("hackrf_set_freq", device, value); }
    void lna(int value) { check("hackrf_set_lna_gain", device, value); }
    void vga(int value) { check("hackrf_set_vga_gain", device, value); }
    void amp(boolean value) { check("hackrf_set_amp_enable", device, (byte) (value ? 1 : 0)); }
    void bias(boolean value) { check("hackrf_set_antenna_enable", device, (byte) (value ? 1 : 0)); }

    void start(MethodHandle callback) {
        MemorySegment stub = Linker.nativeLinker().upcallStub(callback,
                FunctionDescriptor.of(JAVA_INT, ADDRESS), arena);
        check("hackrf_start_rx", device, stub, MemorySegment.NULL);
        started = true;
    }

    void requireStreaming() {
        int status = call("hackrf_is_streaming", device);
        if (status != 1) throw new SourceException("HackRF stream stopped (libhackrf status " + status + ")");
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        SourceException failure = null;
        boolean quiesced = true;
        if (!device.equals(MemorySegment.NULL)) {
            if (started) failure = cleanup(failure, () -> check("hackrf_stop_rx", device));
            failure = cleanup(failure, () -> bias(false));
            try { check("hackrf_close", device); }
            catch (SourceException e) {
                failure = append(failure, e);
                // No proof that native code can no longer invoke the upcall.
                // Keep the arena and process reservation alive until JVM exit.
                quiesced = false;
            }
        }
        if (initialized && quiesced) {
            try { check("hackrf_exit"); }
            catch (SourceException e) { failure = append(failure, e); quiesced = false; }
        }
        if (quiesced) {
            arena.close();
            if (reserved) ACTIVE.set(false);
        }
        if (failure != null) throw failure;
    }

    private static SourceException cleanup(SourceException failure, Runnable action) {
        try { action.run(); return failure; }
        catch (SourceException e) { return append(failure, e); }
    }
    private static SourceException append(SourceException first, SourceException next) {
        if (first == null) return next;
        first.addSuppressed(next);
        return first;
    }
}
