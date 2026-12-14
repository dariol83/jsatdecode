package eu.dariolucia.jsatdecode.source.rtlsdr;

import eu.dariolucia.jsatdecode.api.config.Configuration;
import eu.dariolucia.jsatdecode.api.config.ConfigurationException;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Launch policy for an optional locally managed rtl_tcp executable. Parsing is
 * independent of shells, so quoted arguments behave equally on Windows/Linux.
 */
record RtlTcpLaunchSettings(Mode mode, String executable, List<String> arguments,
                            Path workingDirectory, Path logFile, int startupTimeoutMs,
                            int shutdownTimeoutMs) {
    enum Mode { EXTERNAL, AUTO }

    static RtlTcpLaunchSettings read(Configuration c) {
        String rawMode = optional(c, "server.mode", "external");
        Mode mode = switch (rawMode) {
            case "external" -> Mode.EXTERNAL;
            case "auto" -> Mode.AUTO;
            default -> throw new ConfigurationException("server.mode must be external or auto");
        };
        String defaultExecutable = System.getProperty("os.name", "").toLowerCase(Locale.ROOT)
                .contains("win") ? "rtl_tcp.exe" : "rtl_tcp";
        String executable = optional(c, "server.executable", defaultExecutable).trim();
        if (executable.isEmpty()) throw new ConfigurationException("server.executable cannot be blank");
        String arguments = optional(c, "server.arguments", "-a {host} -p {port} -d 0");
        List<String> parsed = parseArguments(arguments);
        if (parsed.isEmpty()) throw new ConfigurationException("server.arguments cannot be empty");
        return new RtlTcpLaunchSettings(mode, executable, parsed,
                optionalPath(c, "server.working_directory"), optionalPath(c, "server.log_file"),
                bounded(c, "server.startup_timeout_ms", 10_000, 100, 120_000),
                bounded(c, "server.shutdown_timeout_ms", 2_000, 0, 30_000));
    }

    List<String> command(String host, int port, long frequency, int sampleRate) {
        Map<String, String> tokens = Map.of("{host}", host, "{port}", Integer.toString(port),
                "{frequency}", Long.toString(frequency), "{sample_rate}", Integer.toString(sampleRate));
        List<String> command = new ArrayList<>();
        command.add(executable);
        for (String arg : arguments) {
            String expanded = arg;
            for (var entry : tokens.entrySet()) expanded = expanded.replace(entry.getKey(), entry.getValue());
            // Reject misspelled {template} variables rather than giving rtl_tcp bad arguments.
            if (expanded.matches(".*\\{[^{}]+}.*"))
                throw new ConfigurationException("Unknown server.arguments placeholder in: " + expanded);
            command.add(expanded);
        }
        return List.copyOf(command);
    }

    /**
     * Splits a command-line argument list without invoking an operating-system
     * shell. Quotes group whitespace; backslashes remain literal (Windows paths).
     */
    static List<String> parseArguments(String raw) {
        List<String> result = new ArrayList<>();
        StringBuilder arg = new StringBuilder();
        char quote = 0;
        boolean started = false;
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (quote == 0 && Character.isWhitespace(ch)) {
                if (started) {
                    result.add(arg.toString());
                    arg.setLength(0);
                    started = false;
                }
            } else if (ch == '\'' || ch == '"') {
                if (quote == 0) { quote = ch; started = true; }
                else if (quote == ch) quote = 0;
                else { arg.append(ch); started = true; }
            } else {
                arg.append(ch);
                started = true;
            }
        }
        if (quote != 0) throw new ConfigurationException("Unclosed quote in server.arguments");
        if (started) result.add(arg.toString());
        return List.copyOf(result);
    }

    private static String optional(Configuration c, String key, String fallback) {
        return c.asMap().containsKey(key) ? c.getString(key) : fallback;
    }

    private static int bounded(Configuration c, String key, int fallback, int min, int max) {
        int n = c.asMap().containsKey(key) ? c.getInt(key) : fallback;
        if (n < min || n > max) throw new ConfigurationException(key + " must be in [" + min + "," + max + "]");
        return n;
    }

    private static Path optionalPath(Configuration c, String key) {
        String s = optional(c, key, "").trim();
        if (s.isEmpty()) return null;
        try { return Path.of(s).toAbsolutePath().normalize(); }
        catch (RuntimeException e) { throw new ConfigurationException("Invalid path for " + key, e); }
    }
}
