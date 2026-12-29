package urban_infrastructure.authoring.copy;

import static java.util.Objects.requireNonNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.kit.KitPainter;
import org.assemblyengine.extension.api.lowering.Brace;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;
import org.assemblyengine.extension.api.lowering.Part;
import org.assemblyengine.extension.api.lowering.Section;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Position;
import org.assemblyengine.extension.api.space.Side;

/// The kit of a proposal before it is a file, so that the layout can read it: the blocks of its
/// roles, braces and sections as the text writes them. It draws a section only for a line running
/// east, which is the line of a trial, so it turns nothing.
record TrialKit(
    Name name,
    Map<String, BlockState> blocks,
    Map<String, Map<Band, BlockState>> lines,
    Map<String, Map<Spot, String>> drawn,
    Set<String> named)
    implements Kit {
  @Override
  public List<Name> roles() {
    return blocks.keySet().stream().map(Name::new).toList();
  }

  @Override
  public List<Name> braces() {
    return lines.keySet().stream().map(Name::new).toList();
  }

  @Override
  public List<Name> sections() {
    return drawn.keySet().stream().map(Name::new).toList();
  }

  @Override
  public List<Name> parts() {
    return named.stream().map(Name::new).toList();
  }

  @Override
  public boolean hasRole(Name role) {
    return blocks.containsKey(role.text());
  }

  @Override
  public boolean hasBrace(Name brace) {
    return lines.containsKey(brace.text());
  }

  @Override
  public boolean hasSection(Name section) {
    return drawn.containsKey(section.text());
  }

  @Override
  public boolean hasPart(Name part) {
    return named.contains(part.text());
  }

  @Override
  public BlockState role(Name role) {
    return requireNonNull(blocks.get(role.text()), role.text());
  }

  @Override
  public Brace.Parts brace(Name brace, KitPainter painter) {
    Map<Band, BlockState> bands = requireNonNull(lines.get(brace.text()));
    var painted = new ArrayList<Part>();
    for (Band band : Band.values()) {
      painted.add(painter.paint(brace, requireNonNull(bands.get(band))).orElseThrow());
    }
    return new Brace.Parts(painted.get(0), painted.get(1), painted.get(2), painted.get(3));
  }

  @Override
  public List<Section> section(Name section, Side heading, long rise, long run, KitPainter painter)
      throws LoweringRefusal {
    if (heading != Side.EAST) {
      throw new LoweringRefusal("a trial draws a section only toward the east");
    }
    var cells = new ArrayList<Section>();
    requireNonNull(drawn.get(section.text()))
        .forEach((spot, role) ->
            painter
                .paint(new Name(role), requireNonNull(blocks.get(role)))
                .ifPresent(part -> cells.add(new Section(spot.o(), spot.dy(), part))));
    return cells;
  }

  @Override
  public Map<Position, Part> part(Name part, KitPainter painter) {
    throw new IllegalStateException("a trial places no part of a kit");
  }

  @Override
  public boolean hasElse(Name part) {
    return false;
  }

  @Override
  public Name elsePart(Name part) {
    throw new IllegalStateException("no part of a proposal has another");
  }
}
