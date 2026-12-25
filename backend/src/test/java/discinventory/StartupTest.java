package discinventory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import discinventory.testing.AppTest;
import discinventory.testing.Browser;
import discinventory.testing.StubServer;
import java.net.ConnectException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketException;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

@ExtendWith(OutputCaptureExtension.class)
class StartupTest {

  private static final String ACCOUNT = "marked_account";
  private static final String PASSWORD = "marked-password";

  @Test
  void startingDoesNotContactTheDatabaseButARequestDoes(CapturedOutput log) throws Exception {
    try (StubServer database = StubServer.refusingSignIn(ACCOUNT);
        ConfigurableApplicationContext app = start(database.port(), "local")) {
      assertThat(database.visits()).isZero();
      HttpResponse<String> page = new Browser(portOf(app)).get("/");
      assertThat(page.body()).contains("Stand-in front end");
      assertThat(database.visits()).isZero();

      assertThat(new Browser(portOf(app)).get("/api/discs").statusCode()).isEqualTo(401);
      Browser owner = Browser.signedIn(portOf(app));
      assertThat(database.visits()).isZero();

      HttpResponse<String> answer = owner.get("/api/discs");

      assertThat(database.visits()).isEqualTo(1);
      assertThat(answer.statusCode()).isEqualTo(503);
      assertThat(answer.body()).contains("\"code\":\"database_unavailable\"");
      assertThat(answer.body() + log).contains("28P01").doesNotContain(ACCOUNT, PASSWORD);
    }
  }

  @Test
  void onlyThisComputerCanConnect() throws Exception {
    List<InetAddress> otherAddresses =
        NetworkInterface.networkInterfaces()
            .filter(StartupTest::isUp)
            .flatMap(NetworkInterface::inetAddresses)
            .filter(address -> address instanceof Inet4Address && !address.isLoopbackAddress())
            .toList();
    assumeThat(otherAddresses).as("this computer is on a network").isNotEmpty();

    try (ConfigurableApplicationContext app = start(1, "local")) {
      try (Socket socket = new Socket()) {
        socket.connect(new InetSocketAddress("127.0.0.1", portOf(app)), 2000);
      }
      for (InetAddress address : otherAddresses) {
        try (Socket socket = new Socket()) {
          assertThatThrownBy(
                  () -> socket.connect(new InetSocketAddress(address, portOf(app)), 2000))
              .isInstanceOf(ConnectException.class);
        }
      }
    }
  }

  @Test
  void theAppDoesNotStartWithoutAChosenWayToSignIn() {
    assertThatThrownBy(() -> start(1).close())
        .hasStackTraceContaining("Choose exactly one profile: aurora, local or live.");
  }

  private static ConfigurableApplicationContext start(int databasePort, String... profiles) {
    List<String> settings =
        new ArrayList<>(
            List.of(
                "server.port=0",
                // In case one is set on this computer.
                "spring.profiles.active=" + String.join(",", profiles),
                "spring.config.import=",
                "web.frontend-folder=src/test/frontend",
                "database.host=localhost",
                "database.port=" + databasePort,
                "database.name=example",
                "database.user=" + ACCOUNT,
                "database.password=" + PASSWORD,
                "database.region=us-east-1"));
    settings.addAll(AppTest.Settings.signInSettings());
    return new SpringApplicationBuilder(DiscInventoryApplication.class)
        .profiles(profiles)
        .run(settings.stream().map(setting -> "--" + setting).toArray(String[]::new));
  }

  private static int portOf(ConfigurableApplicationContext app) {
    return ((WebServerApplicationContext) app).getWebServer().getPort();
  }

  private static boolean isUp(NetworkInterface network) {
    try {
      return network.isUp();
    } catch (SocketException e) {
      return false;
    }
  }
}
