package urban_infrastructure.authoring;

import earthworks.authoring.CornerRadii;
import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Conduit;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;

/// What the design of one conduit says, the solve's own or another of the site: its line, its type,
/// its size, its shafts and whether it is a drain. Both are read the same way, so that every
/// conduit works out the same shape of every other.
///
/// @param element the conduit
/// @param line its line
/// @param type its type
/// @param size its clear space and layers
/// @param shafts the stations of the line that shafts go up from
/// @param drain whether it is a drain
record ConduitDesign(
    Element element,
    StructureLine line,
    ConduitType type,
    ConduitShape.Size size,
    List<Integer> shafts,
    boolean drain) {
  private static final Name TYPES = new Name("tunnel_type");

  ConduitDesign {
    shafts = List.copyOf(shafts);
  }

  Name name() {
    return element.name();
  }

  /// The type element's name.
  Name typeName() {
    return type.type().name();
  }

  ConduitShape shape(Problem problem) {
    return ConduitShape.of(
        name(),
        drain,
        line,
        size,
        problem::lower,
        shafts,
        type.shaftSize(),
        type.ladder().isPresent());
  }

  /// Reads a conduit along its line.
  ///
  /// @param types finds a type element by its name
  /// @throws Refusal when the design cannot be built from
  static ConduitDesign read(
      Problem problem, Element conduit, StructureLine line, Function<Name, Element> types) {
    Name typeName = conduit.elementOrDefault(StructureMembers.TYPE);
    ConduitType type = ConduitType.read(problem, types.apply(typeName), typeName);
    ConduitShape.Size size =
        type.size(ConduitType.written(conduit, Tunnel.CLEAR_WIDTH))
            .orElseThrow(() ->
                refuse(
                    line,
                    conduit,
                    Tunnel.CLEAR_WIDTH.name(),
                    "The conduit "
                        + conduit.name().text()
                        + " has no clear_width, and its type "
                        + typeName.text()
                        + " gives none."));
    if (size.width() < 1 || size.width() > 65) {
      throw refuse(
          line,
          conduit,
          Tunnel.CLEAR_WIDTH.name(),
          "clear_width of the conduit "
              + conduit.name().text()
              + " is "
              + size.width()
              + ", and it takes 1 to 65.");
    }
    if (ConduitShape.liningCross(size).isEmpty()) {
      throw new Refusal(
              "The type "
                  + typeName.text()
                  + " cannot be laid out: the layers together do not cover all four sides.",
              StructureBlocks.around(line.stations()))
          .at(new StopSubject(typeName, new Name("lining")));
    }
    boolean drain = conduit.has(Conduit.DRAIN.name()) && conduit.choice(Conduit.DRAIN.name()) == 1;
    return new ConduitDesign(conduit, line, type, size, shafts(conduit, line), drain);
  }

  /// The stations of `shafts`, counted on the line, each once and in order.
  private static List<Integer> shafts(Element conduit, StructureLine line) {
    Name member = Conduit.SHAFTS.name();
    var stations = new TreeSet<Integer>();
    if (conduit.has(member)) {
      int length = line.last() - line.first();
      for (long station : conduit.integers(member)) {
        if (station < 0 || station > length) {
          throw refuse(
              line,
              conduit,
              member,
              "shafts of the conduit "
                  + conduit.name().text()
                  + " names station "
                  + station
                  + ", and its stations go from 0 to "
                  + length
                  + ".");
        }
        stations.add(line.first() + (int) station);
      }
    }
    return new ArrayList<>(stations);
  }

  private static Refusal refuse(StructureLine line, Element conduit, Name member, String reason) {
    return new Refusal(reason, StructureBlocks.around(line.stations()))
        .at(new StopSubject(conduit.name(), member));
  }

  /// The other conduits of the site that have a path of their own, in the order of their names. One
  /// that the design takes out is not among them, so what joined it closes there.
  ///
  /// @param own the line of the solve's target, which a stop is shown at
  /// @throws Refusal naming the first of them that cannot be read
  static List<ConduitDesign> others(Problem problem, StructureLine own) {
    var types = types(problem);
    var others = new ArrayList<ConduitDesign>();
    for (Element peer : problem.peers(Conduit.KIND)) {
      if (!peer.has(StructureMembers.PATH.name())
          || peer.has(StructureMembers.CARRIES.name())
          || TakeOut.removed(peer)) {
        continue;
      }
      try {
        others.add(readPeer(problem, peer, types));
      } catch (Refusal | IllegalArgumentException | LaidLine.Unlayable unread) {
        String reason =
            "The conduit "
                + problem.element().name().text()
                + " has to know where the conduit "
                + peer.name().text()
                + " runs, and cannot read it: "
                + unread.getMessage();
        throw new Refusal(reason, StructureBlocks.around(own.stations())).at(own.source());
      }
    }
    return others;
  }

  /// Conduits that may still need the element being taken out. A receipt can name it even after the
  /// two have parted, where its blocks are still in the other's lining or passage. A peer that
  /// cannot be read gives no assurance that deletion is safe, but does not prevent a take-out.
  static List<String> dependents(Problem problem) {
    List<Element> peers =
        problem.peers(Conduit.KIND).stream()
            .filter(peer -> !TakeOut.removed(peer) && !peer.has(StructureMembers.CARRIES.name()))
            .toList();
    if (peers.isEmpty()) {
      return List.of();
    }
    var types = types(problem);
    var names = new ArrayList<String>();
    for (Element peer : peers) {
      if (mayNeed(problem, peer, types)) {
        names.add(peer.name().text());
      }
    }
    return names;
  }

  /// The cells that the remaining conduit can claim, including the shaft up to the site ceiling.
  private static boolean mayNeed(Problem problem, Element peer, TreeMap<String, Element> types) {
    if (!peer.has(StructureMembers.PATH.name())) {
      return true;
    }
    ConduitShape shape;
    try {
      shape = readPeer(problem, peer, types).shape(problem);
    } catch (Refusal | IllegalArgumentException | LaidLine.Unlayable unread) {
      return true;
    }
    var cells = new ArrayList<>(shape.lining().keySet());
    cells.addAll(shape.clear());
    // A junction can turn a shaft to another wall. Include every place the shaft could stand.
    for (ConduitShape.Shaft shaft : shape.shafts()) {
      for (ConduitShape.Shaft place : shape.places().apply(shaft.station())) {
        long top = problem.bounds().max().y();
        cells.addAll(place.inside(top));
        cells.addAll(place.around(top));
        cells.addAll(place.under());
      }
    }
    return !problem.ownBlocks(cells).isEmpty();
  }

  private static TreeMap<String, Element> types(Problem problem) {
    var types = new TreeMap<String, Element>();
    for (Element type : problem.peers(TYPES)) {
      types.put(type.name().text(), type);
    }
    return types;
  }

  private static ConduitDesign readPeer(
      Problem problem, Element peer, TreeMap<String, Element> types) {
    return read(problem, peer, line(problem, peer), name -> type(types, name));
  }

  private static Element type(TreeMap<String, Element> types, Name name) {
    Element type = types.get(name.text());
    if (type == null) {
      throw new IllegalArgumentException(
          "its type " + name.text() + " is not a tunnel_type of the assembly.");
    }
    return type;
  }

  private static StructureLine line(Problem problem, Element peer) {
    List<Position> corners = peer.positions(StructureMembers.PATH.name());
    if (corners.size() < 2 || corners.size() > LaidLine.MAX_CORNERS) {
      throw new IllegalArgumentException("its path has " + corners.size() + " corners.");
    }
    if (LaidLine.length(corners) > LaidLine.MAX_LENGTH) {
      throw new IllegalArgumentException("its path is longer than a line is.");
    }
    List<Long> radii = CornerRadii.read(peer, corners.size(), "path points", problem.bounds());
    LaidLine laid = LaidLine.of(corners, radii);
    return new StructureLine(
        corners,
        radii,
        laid.line(),
        laid.stations(),
        0,
        laid.stations().size() - 1,
        new StopSubject(peer.name(), StructureMembers.PATH.name()));
  }
}
