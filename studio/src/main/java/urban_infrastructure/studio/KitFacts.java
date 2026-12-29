package urban_infrastructure.studio;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import org.assemblyengine.studio.api.SiteFiles;
import org.jspecify.annotations.Nullable;

/// What the Inspector reads of the kit that a structure uses now.
///
/// @param digest the SHA-256 of the file's bytes, in hexadecimal, as a solved file records it
/// @param sections the names of its sections, in the order it writes them
record KitFacts(String digest, List<String> sections) {
  /// The most that is read of a kit's file.
  private static final int MAX_BYTES = 8 << 20;

  /// The kit that a design names, such as `kits/stone.aekit` or `library:kits/stone.aekit`, or null
  /// when it can't be read. A design may name a kit that isn't there yet, and Studio tells the
  /// person of every background task that throws, so this throws nothing.
  static @Nullable KitFacts read(SiteFiles files, String named) {
    try {
      Optional<String> file = LockedLibraries.dataFile(files, named);
      return file.isPresent() ? of(files.readBytes(file.get(), MAX_BYTES)) : null;
    } catch (Exception unread) {
      return null;
    }
  }

  static KitFacts of(byte[] bytes) {
    var sections =
        DesignText.elements(new String(bytes, StandardCharsets.UTF_8)).stream()
            .filter(element -> element.kind().equals("section"))
            .map(DesignText.Element::name)
            .toList();
    try {
      var sha = MessageDigest.getInstance("SHA-256");
      return new KitFacts(HexFormat.of().formatHex(sha.digest(bytes)), sections);
    } catch (NoSuchAlgorithmException missing) {
      throw new IllegalStateException("every JDK has SHA-256", missing);
    }
  }
}
