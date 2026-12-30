package urban_infrastructure.authoring;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.assemblyengine.authoring.api.Builder;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.DesignKey;
import org.assemblyengine.authoring.api.DesignLink;
import org.assemblyengine.authoring.api.DesignRow;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.ElementArea;
import org.assemblyengine.authoring.api.ElementAreaPath;
import org.assemblyengine.authoring.api.Lowering;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.ProposedView;
import org.assemblyengine.authoring.api.SnapshotWorld;
import org.assemblyengine.authoring.api.StoreName;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.lowering.Form;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.read.Value;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;

/// A problem whose element has saved nothing: no solved file, no formation and no store. A solve of
/// it takes the captured world for the ground, as for a structure that was never built. It is the
/// same in all else, and reads nothing of other elements differently.
record Unrecorded(Problem problem) implements Problem {
  @Override
  public Element element() {
    return new Unsaved(problem.element());
  }

  @Override
  public List<StoreName> storeNames() {
    return problem.storeNames().stream().filter(name -> !own(name)).toList();
  }

  @Override
  public Optional<ByteBuffer> storeFile(StoreName name) {
    return own(name) ? Optional.empty() : problem.storeFile(name);
  }

  private boolean own(StoreName name) {
    return name.equals(StructureRecord.store(problem.element().name()));
  }

  @Override
  public Optional<String> kitReference(Member member) {
    return problem.kitReference(member);
  }

  @Override
  public ByteBuffer digestWith(List<Edit> list) {
    return problem.digestWith(list);
  }

  @Override
  public Element named(Name name) {
    return problem.named(name);
  }

  @Override
  public Setting setting(Name name, Name name2) {
    return problem.setting(name, name2);
  }

  @Override
  public SnapshotWorld world() {
    return problem.world();
  }

  @Override
  public Optional<BlockState> defaultBlockState(String block) {
    return problem.defaultBlockState(block);
  }

  @Override
  public Lowering lower(List<Form> list) {
    return problem.lower(list);
  }

  @Override
  public List<ElementArea> otherAreas() {
    return problem.otherAreas();
  }

  @Override
  public List<ElementAreaPath> otherAreaPaths() {
    return problem.otherAreaPaths();
  }

  @Override
  public List<ElementAreaPath> intersectingAreaPaths(List<Box> list) {
    return problem.intersectingAreaPaths(list);
  }

  @Override
  public Box bounds() {
    return problem.bounds();
  }

  @Override
  public List<Box> protections() {
    return problem.protections();
  }

  @Override
  public List<Box> protectionsForNewElement() {
    return problem.protectionsForNewElement();
  }

  @Override
  public List<Position> stranded(List<Position> list) {
    return problem.stranded(list);
  }

  @Override
  public List<Position> stranded(List<Position> list, Map<Position, BlockState> map) {
    return problem.stranded(list, map);
  }

  @Override
  public Map<Position, Builder> builders(List<Position> list) {
    return problem.builders(list);
  }

  @Override
  public Set<Position> ownBlocks(List<Position> list) {
    return problem.ownBlocks(list);
  }

  @Override
  public Map<Position, BlockState> firstBlocks(List<Position> list) {
    return problem.firstBlocks(list);
  }

  @Override
  public Map<Position, BlockState> originalBlocks(List<Position> list) {
    return problem.originalBlocks(list);
  }

  @Override
  public List<Element> peers(Name name) {
    return problem.peers(name);
  }

  @Override
  public List<Element> peersNear(Name name, List<Box> list) {
    return problem.peersNear(name, list);
  }

  @Override
  public List<Element> peersNear(Element element, Name name) {
    return problem.peersNear(element, name);
  }

  @Override
  public List<Element> peersAtEnds(Name name) {
    return problem.peersAtEnds(name);
  }

  @Override
  public List<Element> peersAtEnds(Element element, Name name) {
    return problem.peersAtEnds(element, name);
  }

  @Override
  public List<Name> peerNames(Name name) {
    return problem.peerNames(name);
  }

  @Override
  public Optional<Element> peer(Name name, Name name2) {
    return problem.peer(name, name2);
  }

  @Override
  public List<Name> namedBy(Name name) {
    return problem.namedBy(name);
  }

  @Override
  public List<DesignRow> incoming(DesignLink designLink) {
    return problem.incoming(designLink);
  }

  @Override
  public List<DesignRow> outgoing(DesignLink designLink) {
    return problem.outgoing(designLink);
  }

  @Override
  public void requireOutgoing(DesignLink designLink) {
    problem.requireOutgoing(designLink);
  }

  @Override
  public void predictLinks(DesignLink designLink, List<Name> list) {
    problem.predictLinks(designLink, list);
  }

  @Override
  public void requireUnlinked(DesignLink designLink, List<Name> list) {
    problem.requireUnlinked(designLink, list);
  }

  @Override
  public void requireUnlinked(DesignLink designLink, DesignKey designKey, Name name) {
    problem.requireUnlinked(designLink, designKey, name);
  }

  @Override
  public void requireUnused(Name name) {
    problem.requireUnused(name);
  }

  @Override
  public void requireUnusedOrExact(Name name) {
    problem.requireUnusedOrExact(name);
  }

  @Override
  public void reportPrevious(DesignLink designLink, Name name) {
    problem.reportPrevious(designLink, name);
  }

  @Override
  public void reportPrevious(DesignLink designLink, Name name, DesignKey designKey) {
    problem.reportPrevious(designLink, name, designKey);
  }

  @Override
  public Name firstUnused(List<Name> list) {
    return problem.firstUnused(list);
  }

  @Override
  public ProposedView proposed(DesignEdit.Members members) {
    return problem.proposed(members);
  }

  /// The element without what its last solve saved in it.
  private record Unsaved(Element element) implements Element {
    @Override
    public boolean has(Name member) {
      return !member.equals(StructureMembers.SOLVED.name())
          && !member.equals(StructureMembers.FORMATION.name())
          && element.has(member);
    }

    @Override
    public long integerOrDefault(Member member) {
      return element.integerOrDefault(member);
    }

    @Override
    public Rational numberOrDefault(Member member) {
      return element.numberOrDefault(member);
    }

    @Override
    public int choiceOrDefault(Member member) {
      return element.choiceOrDefault(member);
    }

    @Override
    public long integerOrSetting(Member member) {
      return element.integerOrSetting(member);
    }

    @Override
    public Rational numberOrSetting(Member member) {
      return element.numberOrSetting(member);
    }

    @Override
    public int choiceOrSetting(Member member) {
      return element.choiceOrSetting(member);
    }

    @Override
    public Name elementOrDefault(Member member) {
      return element.elementOrDefault(member);
    }

    @Override
    public ByteBuffer dataFileOrDefault(Member member) {
      return element.dataFileOrDefault(member);
    }

    @Override
    public Kit kitOrDefault(Member member) {
      return element.kitOrDefault(member);
    }

    @Override
    public Name name() {
      return element.name();
    }

    @Override
    public Box box(Name name) {
      return element.box(name);
    }

    @Override
    public long integer(Name name) {
      return element.integer(name);
    }

    @Override
    public List<Position> positions(Name name) {
      return element.positions(name);
    }

    @Override
    public List<Long> integers(Name name) {
      return element.integers(name);
    }

    @Override
    public String resourceId(Name name) {
      return element.resourceId(name);
    }

    @Override
    public int choice(Name name) {
      return element.choice(name);
    }

    @Override
    public int count(Name name) {
      return element.count(name);
    }

    @Override
    public RecordValue record(Name name, int row) {
      return element.record(name, row);
    }

    @Override
    public Rational number(Name name) {
      return element.number(name);
    }

    @Override
    public Setting setting(Name name) {
      return element.setting(name);
    }

    @Override
    public Name element(Name name) {
      return element.element(name);
    }

    @Override
    public Name name(Name name) {
      return element.name(name);
    }

    @Override
    public Name element(Name name, int row) {
      return element.element(name, row);
    }

    @Override
    public ByteBuffer dataFile(Name name) {
      return element.dataFile(name);
    }

    @Override
    public ByteBuffer dataFileDigest(Name name) {
      return element.dataFileDigest(name);
    }

    @Override
    public Kit kit(Name name) {
      return element.kit(name);
    }

    @Override
    public ByteBuffer digest() {
      return element.digest();
    }

    @Override
    public ByteBuffer digestOf(Name name) {
      return element.digestOf(name);
    }

    @Override
    public ByteBuffer digestOf(Name name, int row) {
      return element.digestOf(name, row);
    }

    @Override
    public Value feature(Name name, Name name2) {
      return element.feature(name, name2);
    }

    @Override
    public Value feature(Name name, int row, Name name2) {
      return element.feature(name, row, name2);
    }

    @Override
    public Facet facet(Name name, RoleName roleName) {
      return element.facet(name, roleName);
    }

    @Override
    public Facet facet(Name name, int row, RoleName roleName) {
      return element.facet(name, row, roleName);
    }

    @Override
    public Facet composedFacet(Name name, RoleName roleName) {
      return element.composedFacet(name, roleName);
    }

    @Override
    public Facet composedFacet(Name name, int row, RoleName roleName) {
      return element.composedFacet(name, row, roleName);
    }
  }
}
