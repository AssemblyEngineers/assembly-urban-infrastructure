package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import org.assemblyengine.extension.api.space.Box;

/// Why a survey proposes nothing. It ends the job as stopped, with the reason and the box.
final class Unreadable extends RuntimeException {
  private static final long serialVersionUID = 1L;

  private final transient Box box;

  Unreadable(String reason, Box box) {
    super(reason);
    this.box = box;
  }

  /// The message, which an `Unreadable` is always made with.
  String reason() {
    return requireNonNull(getMessage());
  }

  Box box() {
    return box;
  }
}
