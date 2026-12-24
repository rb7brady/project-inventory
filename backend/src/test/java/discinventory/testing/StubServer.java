package discinventory.testing;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManagerFactory;

/** Listens where a database would and misbehaves in one chosen way, counting who connects. */
public final class StubServer implements AutoCloseable {

  private interface Behavior {
    void meet(Socket socket) throws Exception;
  }

  private static final String KEY_PASSWORD = "only-for-this-test";

  private final ServerSocket listener;
  private final List<Socket> visitors = new CopyOnWriteArrayList<>();

  private StubServer(Behavior behavior) throws IOException {
    listener = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
    Thread.ofVirtual().start(() -> welcome(behavior));
  }

  /** Accepts connections and never says anything. */
  public static StubServer silent() throws IOException {
    return new StubServer(socket -> {});
  }

  /** Refuses every sign-in, as PostgreSQL does for a wrong password. */
  public static StubServer refusingSignIn(String account) throws IOException {
    return new StubServer(socket -> {
      DataInputStream in = new DataInputStream(socket.getInputStream());
      in.readNBytes(in.readInt() - Integer.BYTES);
      ByteArrayOutputStream fields = new ByteArrayOutputStream();
      for (String field :
          List.of(
              "SFATAL", "C28P01", "Mpassword authentication failed for user \"" + account + "\"")) {
        fields.writeBytes(field.getBytes(StandardCharsets.UTF_8));
        fields.write(0);
      }
      fields.write(0);
      DataOutputStream out = new DataOutputStream(socket.getOutputStream());
      out.writeByte('E');
      out.writeInt(fields.size() + Integer.BYTES);
      out.write(fields.toByteArray());
      out.flush();
      socket.close();
    });
  }

  /** Offers encryption with the given certificate. */
  public static StubServer encrypted(SSLContext identity) throws IOException {
    return new StubServer(socket -> {
      socket.getInputStream().readNBytes(8);
      socket.getOutputStream().write('S');
      SSLSocket secure = (SSLSocket) identity.getSocketFactory().createSocket(socket, null, true);
      secure.setUseClientMode(false);
      secure.startHandshake();
      secure.close();
    });
  }

  /** A new self-signed certificate for the given name, both to show and to trust. */
  public static SSLContext certificateFor(String name) throws Exception {
    Path folder = Files.createDirectories(Path.of("target", "test-keys"));
    Path file = folder.resolve(name + ".p12");
    Files.deleteIfExists(file);
    Process keytool =
        new ProcessBuilder(
                Path.of(System.getProperty("java.home"), "bin", "keytool").toString(),
                "-genkeypair",
                "-alias",
                "test",
                "-keyalg",
                "EC",
                "-dname",
                "CN=" + name,
                "-ext",
                "san=dns:" + name,
                "-storetype",
                "PKCS12",
                "-keystore",
                file.toString(),
                "-storepass",
                KEY_PASSWORD)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start();
    if (!keytool.waitFor(30, TimeUnit.SECONDS) || keytool.exitValue() != 0) {
      throw new IllegalStateException("keytool could not make a certificate");
    }
    KeyStore keys = KeyStore.getInstance(file.toFile(), KEY_PASSWORD.toCharArray());
    KeyManagerFactory shown =
        KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
    shown.init(keys, KEY_PASSWORD.toCharArray());
    KeyStore trustedKeys = KeyStore.getInstance("PKCS12");
    trustedKeys.load(null, null);
    trustedKeys.setCertificateEntry("test", keys.getCertificate("test"));
    TrustManagerFactory trusted =
        TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
    trusted.init(trustedKeys);
    SSLContext context = SSLContext.getInstance("TLS");
    context.init(shown.getKeyManagers(), trusted.getTrustManagers(), null);
    return context;
  }

  public int port() {
    return listener.getLocalPort();
  }

  public int visits() {
    return visitors.size();
  }

  private void welcome(Behavior behavior) {
    while (!listener.isClosed()) {
      try {
        Socket socket = listener.accept();
        visitors.add(socket);
        Thread.ofVirtual().start(() -> meet(behavior, socket));
      } catch (IOException e) {
        // Closing the listener ends the wait for the next visitor.
        return;
      }
    }
  }

  private static void meet(Behavior behavior, Socket socket) {
    try {
      behavior.meet(socket);
    } catch (Exception e) {
      // The visitor hung up, as it should when it does not trust this server.
      System.getLogger(StubServer.class.getName())
          .log(System.Logger.Level.DEBUG, "Visitor left", e);
    }
  }

  @Override
  public void close() throws IOException {
    listener.close();
    for (Socket visitor : visitors) {
      visitor.close();
    }
  }
}
