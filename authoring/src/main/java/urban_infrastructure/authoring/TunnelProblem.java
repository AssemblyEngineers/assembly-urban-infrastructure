package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.ElementArea;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// The fresh tunnel has no history, store, fitted ground of its own or elements naming it.
/// Questions about the site go through the caller, including the Engine's lowering and all world
/// and registry reads. The host's solved files and own protections never stand in for those of the
/// tunnel.
record TunnelProblem(
    Problem host,
    SnapshotWorld world,
    Element element,
    long width,
    Set<Position> held,
    List<TypeTunnel.Crossing> crossings,
    List<Box> protections,
    Map<Name, List<Element>> neighbors,
    Map<Stop, Integer> stations)
    implements Problem {
  /// The new element is unnamed, so there is no solved file to read or name to reserve.
  static TunnelProblem of(Problem host, TypeTunnel.Question question) {
    var road = host.element();
    var target = new TunnelElement(new Name("tunnel"), road.name(), Map.of(), question.guardBore());
    var neighbors = new LinkedHashMap<Name, List<Element>>();
    for (var link : TypeTunnel.neighbors(road)) {
      var peers =
          host.incoming(link).stream()
              .<Element>map(row -> new TunnelElement(row.name(), road.name(), row.written(), false))
              .toList();
      neighbors.put(link.kind(), peers);
    }
    return new TunnelProblem(
        host,
        question.before(),
        target,
        question.width(),
        question.carriedCells(),
        question.crossings(),
        host.protectionsForNewElement(),
        neighbors,
        new LinkedHashMap<>());
  }

  /// Keep the exact whole-line station when a check already knows it. The stop's box is for display
  /// and can include an unrelated leg. The ordinary solver returns the same refusal.
  static Refusal atStation(Problem problem, int station, Refusal refusal) {
    if (problem instanceof TunnelProblem trial) {
      trial.stations.put(refusal.stopped().stops().getFirst(), station);
    }
    return refusal;
  }

  /// The held reference layer stands in the survey before the opening has been laid.
  SnapshotWorld before(StructureLine line) {
    return HostBlocks.over(world, HostBlocks.held(this, CarriedDeck.whole(line, width)));
  }

  @Override
  public List<Element> peers(Name kind) {
    return neighbors.getOrDefault(kind, List.of());
  }

  @Override
  public Element named(Name name) {
    return host.named(name);
  }

  @Override
  public Setting setting(Name group, Name member) {
    return host.setting(group, member);
  }

  @Override
  public Box bounds() {
    return host.bounds();
  }

  @Override
  public Optional<BlockState> defaultBlockState(String block) {
    return host.defaultBlockState(block);
  }

  @Override
  public Lowering lower(List<Form> forms) {
    return host.lower(forms);
  }

  @Override
  public Map<Position, Builder> builders(List<Position> positions) {
    return host.builders(positions);
  }

  @Override
  public List<Position> stranded(List<Position> removed) {
    return host.stranded(removed);
  }

  @Override
  public List<Position> stranded(List<Position> removed, Map<Position, BlockState> replacements) {
    return host.stranded(removed, replacements);
  }

  @Override
  public List<Name> namedBy(Name member) {
    return List.of();
  }

  @Override
  public List<ElementArea> otherAreas() {
    throw new UnsupportedOperationException("A tunnel check reads no peer areas.");
  }

  @Override
  public List<StoreName> storeNames() {
    return List.of();
  }

  @Override
  public Optional<ByteBuffer> storeFile(StoreName name) {
    return Optional.empty();
  }
}
