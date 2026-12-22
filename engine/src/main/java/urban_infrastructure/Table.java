package urban_infrastructure;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.assemblyengine.extension.api.lowering.LoweringRefusal;

/// A table of a solved file, which the rest of the file points into by the place of an entry.
///
/// It holds a file to its one encoding: an entry comes once, and the entries are in the order the
/// file first points at them, with none it never points at.
final class Table<T> {
  /// The most entries of a table.
  static final int MAX_ENTRIES = 65_536;

  /// The place that stands for no entry.
  static final int NONE = -1;

  private final Wire wire;
  private final String what;
  private final List<T> entries = new ArrayList<T>();
  private final TreeMap<String, String> keys = new TreeMap<String, String>();

  /// How many entries the file has pointed at, which are the first ones.
  private int used;

  /// @param what an entry in a word or two, for a refusal
  Table(Wire wire, String what) {
    this.wire = wire;
    this.what = what;
  }

  /// Adds the next entry.
  ///
  /// @param key a text that no other entry of the table has
  void add(String key, T entry) throws LoweringRefusal {
    if (keys.put(key, key) != null) throw wire.broken("a " + what + " comes twice");
    entries.add(entry);
  }

  int size() {
    return entries.size();
  }

  T get(int index) {
    return entries.get(index);
  }

  /// Reads a place in the table.
  ///
  /// @param field the field that holds it, for a refusal
  int index(String field) throws LoweringRefusal {
    return index(field, 0);
  }

  /// Reads a place in the table, or [#NONE].
  int optionalIndex(String field) throws LoweringRefusal {
    return index(field, NONE);
  }

  private int index(String field, int least) throws LoweringRefusal {
    int index = wire.word(field, least, entries.size() - 1);
    if (index > used) {
      throw wire.broken("the " + field + " is " + index + ", before anything uses " + used);
    }
    if (index == used) used++;
    return index;
  }

  /// Checks, at the end of the file, that it has pointed at every entry.
  void finish() throws LoweringRefusal {
    if (used != entries.size()) throw wire.broken("nothing uses the " + what + " " + used);
  }
}
