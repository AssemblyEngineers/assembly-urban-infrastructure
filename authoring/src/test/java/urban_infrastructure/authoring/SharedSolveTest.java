package urban_infrastructure.authoring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/// Holds what every kind of structure shares to knowing no bridge, in code and in comments. It
/// reads the sources: a file whose name does not start with `Bridge` may mention a bridge only if
/// it is listed here.
final class SharedSolveTest {
  /// The type language, which describes bridges, walls and tunnels alike, and what of it lays out a
  /// bridge alone.
  private static final Set<String> TYPES =
      Set.of(
          "AbutmentLayout",
          "AnsweredGround",
          "BraceLayout",
          "DeckGaps",
          "DeckLayout",
          "DeckSlabs",
          "DeckShares",
          "Frame",
          "Ground",
          "GuideLayout",
          "KitNames",
          "Members",
          "PartClasses",
          "SectionLayout",
          "StepBlocks",
          "StructureType",
          "TypeDeck",
          "TypeKinds",
          "TypeLayout",
          "TypeReader",
          "TypeRecords",
          "TypeRequest",
          "TypeSpec");

  /// Where the supports of a bridge can stand, and their layout.
  private static final Set<String> SUPPORTS =
      Set.of(
          "SupportJudge",
          "SupportLayout",
          "SupportPlacement",
          "SupportPlaces",
          "SupportRounds",
          "SupportRows",
          "Supports");

  /// What Copy style reads and writes of a bridge, including how it tells one from a wall or a
  /// tunnel.
  private static final Set<String> COPIED =
      Set.of(
          "Aside",
          "BoxReader",
          "CopyStyle",
          "Deck",
          "DeckPath",
          "DeckReader",
          "KindFinder",
          "Kinds",
          "Shape",
          "Siting",
          "Summary",
          "TunnelLine",
          "TunnelProposal",
          "TypeBraces",
          "TypeSupports",
          "Walkable",
          "WallProposal",
          "Webs",
          "package-info");

  /// What lists the kinds one by one, and the fixtures tool, whose picks are of a bridge's slots.
  private static final Set<String> LISTS =
      Set.of(
          "CheckKind",
          "Engine",
          "FixturesTool",
          "JoinedEnds",
          "Library",
          "StructureEdit",
          "StructureMembers",
          "TypeTunnel");

  /// The steps of a carried road that a bridge closes.
  private static final Set<String> CARRIED = Set.of("CarriedSteps");

  @Test
  void onlyTheseFilesMentionABridge() throws IOException {
    var mentions = new TreeSet<String>();
    for (String part : new String[] {"authoring", "engine"}) {
      try (Stream<Path> sources = Files.walk(Path.of(part, "src/main/java"))) {
        for (Path source : sources.filter(file -> file.toString().endsWith(".java")).toList()) {
          String name = source.getFileName().toString().replace(".java", "");
          if (!name.startsWith("Bridge") && Files.readString(source).matches("(?is).*bridge.*")) {
            mentions.add(name);
          }
        }
      }
    }

    var listed = new TreeSet<String>(TYPES);
    listed.addAll(SUPPORTS);
    listed.addAll(COPIED);
    listed.addAll(LISTS);
    listed.addAll(CARRIED);
    assertEquals(listed, mentions);
  }
}
