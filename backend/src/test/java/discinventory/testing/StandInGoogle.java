package discinventory.testing;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Stands in for Google in tests. It signs its answers with its own key, and can be told to get one
 * thing wrong. It exists only here, never in the app.
 */
public final class StandInGoogle {

  /** What is wrong with an answer. */
  public enum Flaw {
    NONE,
    WRONG_KEY,
    UNSIGNED,
    WRONG_ISSUER,
    FOR_ANOTHER_APP,
    EXPIRED,
    WRONG_NONCE,
    NO_NONCE,
    UNVERIFIED_ADDRESS,
    NO_PROOF,
    OUT_OF_ORDER
  }

  private record Approval(Map<String, String> asked, String email, Flaw flaw) {}

  private static final StandInGoogle ONE = new StandInGoogle();

  private final HttpServer server;
  private final RSAKey key;
  private final RSAKey otherKey;
  private final Map<String, Approval> approvals = new ConcurrentHashMap<>();

  private StandInGoogle() {
    try {
      key = new RSAKeyGenerator(2048).keyID("one").generate();
      otherKey = new RSAKeyGenerator(2048).keyID("one").generate();
      server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    } catch (JOSEException | IOException e) {
      throw new IllegalStateException(e);
    }
    server.createContext("/keys", this::giveKeys);
    server.createContext("/token", this::giveProof);
    server.start();
  }

  private static String address() {
    return "http://127.0.0.1:" + ONE.server.getAddress().getPort();
  }

  /** The settings that make the app under test ask here instead of at Google. */
  public static List<String> settings() {
    return List.of(
        "stand-in.issuer=" + address(),
        "stand-in.authorization-uri=" + address() + "/authorize",
        "stand-in.token-uri=" + address() + "/token",
        "stand-in.jwk-set-uri=" + address() + "/keys");
  }

  /**
   * What the person does at Google: picks an account and agrees.
   *
   * @param sentTo where the app sent the browser
   * @return where Google sends the browser back to, without the site's name
   */
  public static String approve(String sentTo, String email, Flaw flaw) {
    if (!sentTo.startsWith(address() + "/authorize?")) {
      throw new IllegalArgumentException("The app led somewhere else: " + sentTo);
    }
    Map<String, String> asked = parse(URI.create(sentTo).getRawQuery());
    String code = UUID.randomUUID().toString();
    ONE.approvals.put(code, new Approval(asked, email, flaw));
    return URI.create(asked.get("redirect_uri")).getPath()
        + "?code="
        + code
        + "&state="
        + URLEncoder.encode(asked.get("state"), StandardCharsets.UTF_8);
  }

  public static Map<String, String> parse(String query) {
    Map<String, String> values = new HashMap<>();
    for (String pair : query.split("&")) {
      int equals = pair.indexOf('=');
      values.put(decode(pair.substring(0, equals)), decode(pair.substring(equals + 1)));
    }
    return values;
  }

  private static String decode(String text) {
    return URLDecoder.decode(text, StandardCharsets.UTF_8);
  }

  private void giveKeys(HttpExchange exchange) throws IOException {
    answer(exchange, 200, new JWKSet(key.toPublicJWK()).toString());
  }

  /** Works once for each code, and only for the app that asked, as Google does. */
  private void giveProof(HttpExchange exchange) throws IOException {
    Map<String, String> sent =
        parse(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
    Approval approval = approvals.remove(sent.getOrDefault("code", ""));
    if (approval == null || !provesItAsked(sent, approval.asked())) {
      answer(exchange, 400, "{\"error\": \"invalid_grant\"}");
      return;
    }
    if (approval.flaw() == Flaw.OUT_OF_ORDER) {
      answer(exchange, 500, "{}");
      return;
    }
    String proof =
        approval.flaw() == Flaw.NO_PROOF ? "" : "\"id_token\": \"" + proofOf(approval) + "\",";
    answer(
        exchange,
        200,
        "{%s \"access_token\": \"unused\", \"token_type\": \"Bearer\", \"expires_in\": 3600}"
            .formatted(proof));
  }

  private static boolean provesItAsked(Map<String, String> sent, Map<String, String> asked) {
    String verifier = sent.getOrDefault("code_verifier", "");
    return hash(verifier).equals(asked.get("code_challenge"))
        && asked.get("redirect_uri").equals(sent.get("redirect_uri"));
  }

  private String proofOf(Approval approval) {
    Flaw flaw = approval.flaw();
    Instant now = Instant.now();
    Instant issued = flaw == Flaw.EXPIRED ? now.minus(Duration.ofHours(2)) : now;
    JWTClaimsSet.Builder claims =
        new JWTClaimsSet.Builder()
            .issuer(flaw == Flaw.WRONG_ISSUER ? "https://evil.example" : address())
            .audience(
                flaw == Flaw.FOR_ANOTHER_APP ? "another-app" : approval.asked().get("client_id"))
            .subject("1234567890")
            .issueTime(Date.from(issued))
            .expirationTime(Date.from(issued.plus(Duration.ofHours(1))))
            .claim("email", approval.email())
            .claim("email_verified", flaw != Flaw.UNVERIFIED_ADDRESS)
            .claim("name", "Sam Example");
    if (flaw != Flaw.NO_NONCE) {
      claims.claim("nonce", flaw == Flaw.WRONG_NONCE ? "x" : approval.asked().get("nonce"));
    }
    if (flaw == Flaw.UNSIGNED) {
      return new PlainJWT(claims.build()).serialize();
    }
    try {
      SignedJWT signed =
          new SignedJWT(
              new JWSHeader.Builder(JWSAlgorithm.RS256).keyID("one").build(), claims.build());
      signed.sign(new RSASSASigner(flaw == Flaw.WRONG_KEY ? otherKey : key));
      return signed.serialize();
    } catch (JOSEException e) {
      throw new IllegalStateException(e);
    }
  }

  public static String hash(String text) {
    try {
      return Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static void answer(HttpExchange exchange, int status, String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().add("Content-Type", "application/json");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }
}
