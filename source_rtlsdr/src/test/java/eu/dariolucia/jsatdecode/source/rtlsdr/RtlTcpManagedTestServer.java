package eu.dariolucia.jsatdecode.source.rtlsdr;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;

/** Child process fixture for cross-platform ProcessBuilder integration tests. */
public final class RtlTcpManagedTestServer {
    private RtlTcpManagedTestServer() { }

    /** @param args --port N, --mode normal|exit|sleep, optional --marker text */
    public static void main(String[] args) throws Exception {
        int port = -1;
        String mode = "normal", marker = "";
        for (int i = 0; i < args.length; i++) switch (args[i]) {
            case "--port" -> port = Integer.parseInt(args[++i]);
            case "--mode" -> mode = args[++i];
            case "--marker" -> marker = args[++i];
            default -> throw new IllegalArgumentException("Unknown fixture argument: " + args[i]);
        }
        System.out.println("fixture mode=" + mode + " marker=" + marker);
        System.out.flush();
        if (mode.equals("exit")) System.exit(17);
        if (mode.equals("sleep")) { Thread.sleep(60_000); return; }
        if (port < 1) throw new IllegalArgumentException("--port required");
        try (ServerSocket server = new ServerSocket(port, 1, InetAddress.getByName("127.0.0.1"));
             Socket client = server.accept()) {
            DataOutputStream out = new DataOutputStream(client.getOutputStream());
            DataInputStream in = new DataInputStream(client.getInputStream());
            out.writeBytes("RTL0"); out.writeInt(5); out.writeInt(29); out.flush();
            for (int i = 0; i < 5; i++) { in.readUnsignedByte(); in.readInt(); }
            out.write(new byte[]{0, (byte) 255, 127, (byte) 128, 64, (byte) 192, 127, (byte) 128});
            out.flush();
            while (in.read() != -1) { /* source closes stream */ }
        }
    }
}
