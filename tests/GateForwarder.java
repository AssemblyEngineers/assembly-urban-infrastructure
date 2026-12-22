import java.io.IOException;
import java.net.ConnectException;
import java.net.ServerSocket;
import java.net.Socket;

/// Carries the sandbox's published port to the sync mod, which listens on the container's loopback
/// address alone. The gate compiles it for the image's Java and runs it in the server's network.
public final class GateForwarder {
  private GateForwarder() {}

  /// Listens on the first port and forwards each connection to the second on loopback.
  public static void main(String[] args) throws IOException {
    int listen = Integer.parseInt(args[0]);
    int sync = Integer.parseInt(args[1]);
    try (var listener = new ServerSocket(listen)) {
      while (true) {
        var client = listener.accept();
        new Thread(() -> forward(client, sync)).start();
      }
    }
  }

  /// The mod binds whichever loopback address its Java prefers, so both are tried.
  private static Socket connect(int port) throws IOException {
    try {
      return new Socket("127.0.0.1", port);
    } catch (ConnectException notThere) {
      return new Socket("::1", port);
    }
  }

  private static void forward(Socket client, int port) {
    try (client;
        var sync = connect(port)) {
      var requests = new Thread(() -> pipe(client, sync));
      requests.setDaemon(true);
      requests.start();
      pipe(sync, client);
    } catch (IOException closed) {
      // The server can still be starting or stopping.
    }
  }

  private static void pipe(Socket from, Socket to) {
    try {
      from.getInputStream().transferTo(to.getOutputStream());
      to.shutdownOutput();
    } catch (IOException closed) {
      close(to);
    }
  }

  private static void close(Socket socket) {
    try {
      socket.close();
    } catch (IOException ignored) {
      // The peer already disconnected.
    }
  }
}
