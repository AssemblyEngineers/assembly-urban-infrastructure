package urban_infrastructure.authoring;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Position;
import urban_infrastructure.Bridge;
import urban_infrastructure.Conduit;
import urban_infrastructure.Culvert;
import urban_infrastructure.Fixtures;
import urban_infrastructure.Lock;
import urban_infrastructure.StructureMembers;
import urban_infrastructure.Tunnel;
import urban_infrastructure.Wall;

/// A new element of a kind of this component, as an edit that a solver of another component
/// proposes beside its solved file. A road that needs a bridge proposes one, and a person accepts
/// or refuses it with the rest of the road's answer. Nothing here writes a file or changes the
/// design: the caller puts the edit in its own `Solution`.
///
/// A road that carries itself over a gap, between two places on its own line:
///
/// ```java
/// DesignEdit.NewElement bridge =
///     StructureEdit.of(
///         StructureEdit.Kind.BRIDGE,
///         new Name("gorge_crossing"),
///         List.of(
///             Edit.word(StructureMembers.CARRIES.name(), problem.element().name()),
///             new Edit(StructureMembers.FROM_AT.name(), "[12, 64, 8]"),
///             new Edit(StructureMembers.TO_AT.name(), "[40, 64, 8]")));
/// ```
///
/// Only what the caller gives is written, so every other member has the kind's default. The edit is
/// written in the design file that holds the solved element. For another file, make a
/// `DesignEdit.NewElement` with the same parts and that file.
///
/// What is checked is what needs no site: that each member is one the kind has and a design may
/// write, that none is given twice, that the members the kind requires are there, and that there is
/// one line, a path of two corners or more or else `carries`. Each refusal is an
/// `IllegalArgumentException` with a sentence that names the fault. Values are not read, and
/// whether the structure can be built is the answer of its own solve.
///
/// The Engine has rules of its own for a proposed element:
///
/// * The solver's component requires `urban_infrastructure`, and the site's `uses` lists it.
/// * Where the site already has an element of this name and kind, the edit does nothing, whatever
///   its members are. So a second solve proposes nothing, and a road can add a bridge but cannot
///   change it later. A person changes it in the design. Give the ends as places, `from_at` and
///   `to_at`, since the stations `from` and `to` count from the start of the road, and the element
///   would move along the road when that start does.
/// * Where the name belongs to anything else, the Engine refuses the whole solution, as it does for
///   a value that does not bind.
/// * Two edits of one solution that add an element of the same name fail the solve: the Engine says
///   that a solution edits the name twice. Give each new element a name of its own.
/// * The new structure is not solved yet. Once the solution is accepted, `ae solve --stale` solves
///   it.
public final class StructureEdit {
  private static final String COMPONENT = "urban_infrastructure";
  private static final Name PATH = StructureMembers.PATH.name();
  private static final Name CARRIES = StructureMembers.CARRIES.name();

  /// The kinds that can be written, one for each kind of element of this component that a solver
  /// may propose.
  public enum Kind {
    /// A `bridge`.
    BRIDGE(Bridge.KIND, Bridge.members()),
    /// A `wall`.
    WALL(Wall.KIND, Wall.members()),
    /// A `tunnel`.
    TUNNEL(Tunnel.KIND, Tunnel.members()),
    /// A `fixtures` element.
    FIXTURES(Fixtures.KIND, Fixtures.members()),
    /// A `lock`.
    LOCK(Lock.KIND, Lock.members()),
    /// A `culvert`.
    CULVERT(Culvert.KIND, Culvert.members()),
    /// A `conduit`.
    CONDUIT(Conduit.KIND, Conduit.members());

    private final Name element;
    private final List<Member> members;

    Kind(Name element, List<Member> members) {
      this.element = element;
      this.members = members;
    }
  }

  private StructureEdit() {}

  /// An element whose line is that of another element, which `members` names in `carries`.
  ///
  /// @param kind the kind of the element
  /// @param name the name of the element
  /// @param members the values of the members to write, as they are written in a design file
  /// @return the edit, for the list of edits of a `Solution`
  /// @throws IllegalArgumentException when the members have a fault that shows without the site,
  ///   `path` among them
  public static DesignEdit.NewElement of(Kind kind, Name name, List<Edit> members) {
    requireParts(kind, name, members);
    for (Edit edit : members) {
      if (edit.member().equals(PATH)) {
        throw new IllegalArgumentException(
            described(kind, name)
                + " gives path as a member. Pass its corners to of(kind, name, path, members).");
      }
    }
    return element(kind, name, members);
  }

  /// An element on a line of its own.
  ///
  /// @param kind the kind of the element
  /// @param name the name of the element
  /// @param path the corners of its line, in order, with their heights
  /// @param members the values of the other members to write, as they are written in a design file
  /// @return the edit, for the list of edits of a `Solution`
  /// @throws IllegalArgumentException when the path has fewer than two corners or the members have
  ///   a fault that shows without the site
  public static DesignEdit.NewElement of(
      Kind kind, Name name, List<Position> path, List<Edit> members) {
    requireParts(kind, name, members);
    Objects.requireNonNull(path, "a structure edit needs its path");
    if (path.size() < 2) {
      throw new IllegalArgumentException(
          described(kind, name)
              + " has a path of "
              + path.size()
              + (path.size() == 1 ? " corner" : " corners")
              + ", and a line needs 2 or more.");
    }

    var whole = new ArrayList<Edit>();
    whole.add(new Edit(PATH, written(path)));
    whole.addAll(members);
    return element(kind, name, whole);
  }

  private static void requireParts(Kind kind, Name name, List<Edit> members) {
    Objects.requireNonNull(kind, "a structure edit needs its kind");
    Objects.requireNonNull(name, "a structure edit needs its name");
    Objects.requireNonNull(members, "a structure edit needs its members");
  }

  private static DesignEdit.NewElement element(Kind kind, Name name, List<Edit> edits) {
    Map<Name, Edit> given = given(kind, name, edits);
    requireRequired(kind, name, given);
    requireOneLine(kind, name, given);
    return new DesignEdit.NewElement(COMPONENT, kind.element, name, List.copyOf(edits));
  }

  /// The values by member, once each is a member that a design can write and has one value.
  private static Map<Name, Edit> given(Kind kind, Name name, List<Edit> edits) {
    var declared = new LinkedHashMap<Name, Member>();
    for (Member member : kind.members) {
      declared.put(member.name(), member);
    }

    var given = new LinkedHashMap<Name, Edit>();
    for (Edit edit : edits) {
      Member member = declared.get(edit.member());
      if (member == null) {
        throw new IllegalArgumentException(
            described(kind, name)
                + " gives "
                + edit.member().text()
                + ", and a "
                + kind.element.text()
                + " element has no such member.");
      }
      if (member.dataFileKind() == Member.DataFileKind.SOLVED) {
        throw new IllegalArgumentException(
            described(kind, name)
                + " gives "
                + edit.member().text()
                + ", which its solver writes. Leave it out.");
      }
      if (given.put(edit.member(), edit) != null) {
        throw new IllegalArgumentException(
            described(kind, name)
                + " gives two values for "
                + edit.member().text()
                + ". Give each member once.");
      }
    }
    return given;
  }

  private static void requireRequired(Kind kind, Name name, Map<Name, Edit> given) {
    for (Member member : kind.members) {
      if (member.presence() == Member.Presence.REQUIRED && !given.containsKey(member.name())) {
        throw new IllegalArgumentException(
            described(kind, name)
                + " gives no "
                + member.name().text()
                + ", which a "
                + kind.element.text()
                + " element needs.");
      }
    }
  }

  private static void requireOneLine(Kind kind, Name name, Map<Name, Edit> given) {
    boolean own = given.containsKey(PATH);
    boolean carried = given.containsKey(CARRIES);
    if (own && carried) {
      throw new IllegalArgumentException(
          described(kind, name) + " gives both a path and carries. Give one of them.");
    }
    if (!own && !carried) {
      throw new IllegalArgumentException(
          described(kind, name)
              + " has no line. Give it a path, or name in carries the element it follows.");
    }
  }

  private static String described(Kind kind, Name name) {
    return "The " + kind.element.text() + " " + name.text();
  }

  private static String written(List<Position> path) {
    return path.stream()
        .map(at -> "[" + at.x() + ", " + at.y() + ", " + at.z() + "]")
        .collect(Collectors.joining(", ", "[", "]"));
  }
}
