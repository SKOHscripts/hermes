import java.net.*;

// TEMPORARY, with evidence.yml: is a port free again while a client of the closed server is still open?
public class Port {
    static void bind(String when, int port) {
        try (var again = new ServerSocket()) {
            again.bind(new InetSocketAddress("127.0.0.1", port));
            System.out.println(when + ": free");
        } catch (Exception e) {
            System.out.println(when + ": " + e.getMessage());
        }
    }

    public static void main(String[] args) throws Exception {
        var server = new ServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0));
        int port = server.getLocalPort();
        var client = new Socket("127.0.0.1", port);
        server.accept().close();
        server.close();
        bind("client still open", port);
        client.close();
        Thread.sleep(200);
        bind("client closed", port);
    }
}
