package urban_infrastructure.authoring;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.Map;
import org.assemblyengine.authoring.api.DesignValue;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.RoleName;
import org.assemblyengine.extension.api.Setting;
import org.assemblyengine.extension.api.kit.Kit;
import org.assemblyengine.extension.api.read.Facet;
import org.assemblyengine.extension.api.read.Value;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;

/// The design members that the checks read of a new tunnel and of the existing structures of its
/// host. A new tunnel has no solved files. The neighbors have only their written ends.
record TunnelElement(Name name, Name road, Map<Name, DesignValue> ends, boolean guardBore)
    implements Element {
  @Override
  public boolean has(Name member) {
    return member.equals(StructureMembers.CARRIES.name())
        || ends.containsKey(member)
        || guardBore && member.equals(Tunnel.GUARD.name());
  }

  @Override
  public Name element(Name member) {
    if (member.equals(StructureMembers.CARRIES.name())) {
      return road;
    }
    throw unavailable();
  }

  @Override
  public long integer(Name member) {
    if (ends.get(member) instanceof DesignValue.IntegerValue value) {
      return value.value();
    }
    throw unavailable();
  }

  @Override
  public List<Long> integers(Name member) {
    if (ends.get(member) instanceof DesignValue.Integers values) {
      return values.values();
    }
    throw unavailable();
  }

  /// A new tunnel and a projected neighbor have no other readable members.
  private IllegalStateException unavailable() {
    return new IllegalStateException("No such member of " + name.text() + " in the tunnel check.");
  }

  @Override
  public int choice(Name member) {
    if (guardBore && member.equals(Tunnel.GUARD.name())) {
      return TunnelStructure.BORE;
    }
    throw unavailable();
  }

  @Override
  public long integerOrDefault(Member member) {
    throw unavailable();
  }

  @Override
  public Rational numberOrDefault(Member member) {
    throw unavailable();
  }

  @Override
  public int choiceOrDefault(Member member) {
    throw unavailable();
  }

  @Override
  public long integerOrSetting(Member member) {
    throw unavailable();
  }

  @Override
  public Rational numberOrSetting(Member member) {
    throw unavailable();
  }

  @Override
  public int choiceOrSetting(Member member) {
    throw unavailable();
  }

  @Override
  public Name elementOrDefault(Member member) {
    throw unavailable();
  }

  @Override
  public ByteBuffer dataFileOrDefault(Member member) {
    throw unavailable();
  }

  @Override
  public Kit kitOrDefault(Member member) {
    throw unavailable();
  }

  @Override
  public List<Position> positions(Name member) {
    throw unavailable();
  }

  @Override
  public Box box(Name member) {
    throw unavailable();
  }

  @Override
  public String resourceId(Name member) {
    throw unavailable();
  }

  @Override
  public int count(Name member) {
    throw unavailable();
  }

  @Override
  public RecordValue record(Name member, int index) {
    throw unavailable();
  }

  @Override
  public Rational number(Name member) {
    throw unavailable();
  }

  @Override
  public Setting setting(Name setting) {
    throw unavailable();
  }

  @Override
  public Name name(Name member) {
    throw unavailable();
  }

  @Override
  public Name element(Name member, int index) {
    throw unavailable();
  }

  @Override
  public ByteBuffer dataFile(Name member) {
    throw unavailable();
  }

  @Override
  public ByteBuffer dataFileDigest(Name member) {
    throw unavailable();
  }

  @Override
  public Kit kit(Name member) {
    throw unavailable();
  }

  @Override
  public ByteBuffer digest() {
    throw unavailable();
  }

  @Override
  public ByteBuffer digestOf(Name member) {
    throw unavailable();
  }

  @Override
  public ByteBuffer digestOf(Name member, int index) {
    throw unavailable();
  }

  @Override
  public Value feature(Name member, Name feature) {
    throw unavailable();
  }

  @Override
  public Value feature(Name member, int index, Name feature) {
    throw unavailable();
  }

  @Override
  public Facet facet(Name member, RoleName role) {
    throw unavailable();
  }

  @Override
  public Facet facet(Name member, int index, RoleName role) {
    throw unavailable();
  }

  @Override
  public Facet composedFacet(Name member, RoleName role) {
    throw unavailable();
  }

  @Override
  public Facet composedFacet(Name member, int index, RoleName role) {
    throw unavailable();
  }
}
