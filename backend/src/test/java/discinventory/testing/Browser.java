package discinventory.testing;

import discinventory.testing.StandInGoogle.Flaw;
import java.io.IOException;
import java.net.HttpCookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Sends real requests to the app under test, as if they were for localhost:8080, and keeps its
 * cookies. It does not follow redirects by itself.
 */
public final class Browser {

  public static final String USUAL_HOST = "localhost:8080";

  private final HttpClient client = HttpClient.newHttpClient();
  private final int port;
  private final Map<String, String> cookies = new LinkedHashMap<>();

  public Browser(int port) {
    this.port = port;
  }

  /** A browser in which the owner has signed in, in the ordinary way. */
  public static Browser signedIn(int port) throws IOException, InterruptedException {
    Browser browser = new Browser(port);
    HttpResponse<String> back = browser.signIn(TestSettings.OWNER, Flaw.NONE);
    if (!back.headers().firstValue("Location").equals(java.util.Optional.of("/"))) {
      throw new IllegalStateException("The owner could not sign in: " + back.headers().map());
    }
    return browser;
  }

  /** Goes to the stand-in for Google, picks an account, and returns what the app says then. */
  public HttpResponse<String> signIn(String email, Flaw flaw)
      throws IOException, InterruptedException {
    return get(StandInGoogle.approve(startSignIn("/api/sign-in"), email, flaw));
  }

  /** Where the app sends the browser. */
  public String startSignIn(String path) throws IOException, InterruptedException {
    return get(path).headers().firstValue("Location").orElseThrow();
  }

  public HttpResponse<String> get(String path) throws IOException, InterruptedException {
    return send("GET", path, USUAL_HOST);
  }

  /** A change, as the app's own pages make it: with the page token. */
  public HttpResponse<String> change(String method, String path)
      throws IOException, InterruptedException {
    get("/api/session");
    return send(method, path, USUAL_HOST, "X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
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
    if (!cookies.isEmpty()) {
      request.header(
          "Cookie",
          cookies.entrySet().stream()
              .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
              .collect(Collectors.joining("; ")));
    }
    HttpResponse<String> answer = client.send(request.build(), BodyHandlers.ofString());
    answer.headers().allValues("Set-Cookie").forEach(this::keep);
    return answer;
  }

  private void keep(String header) {
    HttpCookie cookie = HttpCookie.parse(header).getFirst();
    if (cookie.getMaxAge() == 0) {
      cookies.remove(cookie.getName());
    } else {
      cookies.put(cookie.getName(), cookie.getValue());
    }
  }

  /** The cookies as they are now. Changing them changes what is sent. */
  public Map<String, String> cookies() {
    return cookies;
  }
}
