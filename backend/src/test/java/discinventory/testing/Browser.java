package discinventory.testing;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;

/** Sends real requests to the app under test, as if they were for localhost:8080. */
public final class Browser {

  public static final String USUAL_HOST = "localhost:8080";

  private final HttpClient client = HttpClient.newHttpClient();
  private final int port;

  public Browser(int port) {
    this.port = port;
  }

  public HttpResponse<String> get(String path) throws IOException, InterruptedException {
    return send("GET", path, USUAL_HOST);
  }

  /** Extra headers are given as name, value, name, value. */
  public HttpResponse<String> send(String method, String path, String host, String... headers)
      throws IOException, InterruptedException {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
            .method(method, HttpRequest.BodyPublishers.noBody())
            .timeout(Duration.ofSeconds(30))
            .header("Host", host);
    if (headers.length > 0) {
      request.headers(headers);
    }
    return client.send(request.build(), BodyHandlers.ofString());
  }
}
