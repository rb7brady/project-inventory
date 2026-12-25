package discinventory.settings;

import discinventory.database.LogCleaner;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.services.ssm.SsmClient;
import software.amazon.awssdk.services.ssm.model.GetParametersResponse;
import software.amazon.awssdk.services.ssm.model.Parameter;

/** Reads the settings from AWS Parameter Store, all in one request. */
final class ParameterStore implements SettingsSource {

  private final Supplier<SsmClient> clients;
  private final String folder;
  private final LogCleaner cleaner;

  /**
   * @param clients makes a client for one read, so that no AWS identity is kept
   * @param folder what every name starts with, such as /disc-inventory
   */
  ParameterStore(Supplier<SsmClient> clients, String folder, LogCleaner cleaner) {
    this.clients = clients;
    this.folder = folder;
    this.cleaner = cleaner;
  }

  @Override
  public Map<Setting, String> read() {
    List<String> names = Stream.of(Setting.values()).map(this::nameOf).toList();
    try (SsmClient client = clients.get()) {
      GetParametersResponse answer =
          client.getParameters(request -> request.names(names).withDecryption(true));
      Map<Setting, String> values = new EnumMap<>(Setting.class);
      for (Parameter parameter : answer.parameters()) {
        for (Setting setting : Setting.values()) {
          if (nameOf(setting).equals(parameter.name())) {
            values.put(setting, parameter.value());
          }
        }
      }
      return values;
    } catch (SdkException e) {
      throw new SettingsUnavailableException(
          "Parameter Store did not answer: " + cleaner.summary(e));
    }
  }

  private String nameOf(Setting setting) {
    return folder + "/" + setting.label();
  }
}
