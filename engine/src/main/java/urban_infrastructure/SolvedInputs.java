package urban_infrastructure;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.Name;

/// What a structure was solved from, as digests. The solver saves them and the lowerer compares
/// them, so a solved file whose inputs have changed is refused.
///
/// Each kind builds its inputs in one method of the engine part, which its solver calls too. The
/// two can then not disagree about which members count or in what order.
public final class SolvedInputs {
  private final Name kind;
  private final ByteBuffer own;
  private final List<Name> members = new ArrayList<Name>();
  private final List<Long> indexes = new ArrayList<Long>();
  private final List<ByteBuffer> digests = new ArrayList<ByteBuffer>();

  /// Starts with the structure itself.
  ///
  /// @param kind the name of the structure's kind, which no digest covers
  /// @param own the digest of the structure's own members, which leaves out its data files
  public SolvedInputs(Name kind, ByteBuffer own) {
    this.kind = kind;
    this.own = own;
  }

  /// Adds the element or the data file that a member names.
  ///
  /// @param member the member's name
  /// @param digest the digest of the element or of the file's bytes
  /// @return these inputs
  public SolvedInputs with(Name member, ByteBuffer digest) {
    return with(member, 0, digest);
  }

  /// Adds one of the elements that a member with a list of names holds.
  ///
  /// @param member the member's name
  /// @param index the place of the element's name in the list, from 0
  /// @param digest the digest of the element
  /// @return these inputs
  public SolvedInputs with(Name member, int index, ByteBuffer digest) {
    members.add(member);
    indexes.add(Long.valueOf(index));
    digests.add(digest);
    return this;
  }

  /// @return the name of the structure's kind
  public Name kind() {
    return kind;
  }

  /// @return the digest of the structure's own members
  public ByteBuffer own() {
    return own;
  }

  /// @return how many elements and data files were added
  public int size() {
    return members.size();
  }

  /// @param i the place of an input in the order they were added, from 0
  /// @return the member that names it
  public Name member(int i) {
    return members.get(i);
  }

  /// @param i the place of an input in the order they were added, from 0
  /// @return its place in its member's list, 0 for a member that names one
  public int index(int i) {
    return (int) indexes.get(i).longValue();
  }

  /// @param i the place of an input in the order they were added, from 0
  /// @return its digest
  public ByteBuffer digest(int i) {
    return digests.get(i);
  }
}
