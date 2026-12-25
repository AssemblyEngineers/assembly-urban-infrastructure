package urban_infrastructure.authoring.check;

import java.util.List;

/// The rows that only fixtures have.
final class FixtureRows {
  static final List<CheckRow> ROWS =
      List.of(
          new CheckRow(
              "parts_stand", "Every part stands on a solid cell.", CheckFixtures::unsupported),
          new CheckRow(
              "links_meet_parts",
              "Every run meets a part at both of its ends.",
              CheckFixtures::loose));

  private FixtureRows() {}
}
