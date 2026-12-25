package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.Optional;
import java.util.OptionalLong;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.RecordValue;
import org.assemblyengine.extension.api.space.Box;

/// The members of a type, or the fields of one of its records, with stops that name the type, the
/// record, the field and the value.
final class TypeFields {
  private static final int MOST_RECORDS = 64;

  private final Box site;
  private final Name type;
  private final Element element;
  private final RecordValue record;
  private final Name member;
  private final int row;

  private TypeFields(
      Box site, Name type, Element element, RecordValue record, Name member, int row) {
    this.site = site;
    this.type = type;
    this.element = element;
    this.record = record;
    this.member = member;
    this.row = row;
  }

  static TypeFields of(Box site, Name type, Element element) {
    return new TypeFields(site, type, element, null, null, -1);
  }

  /// How many records a member has, at most 64.
  int count(String records) {
    return count(records, MOST_RECORDS);
  }

  /// The same for a member that takes another number of records.
  int count(String records, int most) {
    Name name = new Name(records);
    int count = element.has(name) ? element.count(name) : 0;
    return checkedCount(name, count, most);
  }

  /// The same for a member that a type has to write.
  int requiredCount(String records) {
    Name name = new Name(records);
    return checkedCount(name, element.count(name), MOST_RECORDS);
  }

  private int checkedCount(Name name, int count, int most) {
    if (count > most) {
      throw refusal(name.text() + " has " + count + " records, more than " + most)
          .at(new StopSubject(type, name));
    }
    return count;
  }

  /// The fields of one record.
  TypeFields record(String records, int index) {
    Name name = new Name(records);
    return new TypeFields(site, type, element, element.record(name, index), name, index);
  }

  boolean has(String field) {
    Name name = new Name(field);
    return record == null ? element.has(name) : record.has(name);
  }

  long integer(String field, long fallback, long minimum, long maximum) {
    return has(field) ? inRange(field, value(field), minimum, maximum) : fallback;
  }

  OptionalLong integer(String field, long minimum, long maximum) {
    return has(field)
        ? OptionalLong.of(inRange(field, value(field), minimum, maximum))
        : OptionalLong.empty();
  }

  private long value(String field) {
    Name name = new Name(field);
    return record == null ? element.integer(name) : record.integer(name);
  }

  private long inRange(String field, long value, long minimum, long maximum) {
    if (value < minimum || value > maximum) {
      throw stop(field, field + " is " + value + ", outside " + minimum + " to " + maximum);
    }
    return value;
  }

  /// A number field, or null when it is left out.
  Ratio number(String field, long minimum, long maximum) {
    return has(field) ? requiredNumber(field, minimum, maximum) : null;
  }

  /// A number that the design has to write, so there is no asking whether it did.
  Ratio requiredNumber(String field, long minimum, long maximum) {
    Name name = new Name(field);
    Rational written = record == null ? element.number(name) : record.number(name);
    Ratio value = Ratio.of(written);
    if (value.compareTo(Ratio.of(minimum)) < 0 || value.compareTo(Ratio.of(maximum)) > 0) {
      String text = written.numerator() + "/" + written.denominator();
      throw stop(field, field + " is " + text + ", outside " + minimum + " to " + maximum);
    }
    return value;
  }

  Ratio number(String field, long minimum, long maximum, Ratio fallback) {
    Ratio value = number(field, minimum, maximum);
    return value == null ? fallback : value;
  }

  /// The place of the written word among a choice's, or of the default.
  int choice(String field, int fallback) {
    if (!has(field)) {
      return fallback;
    }
    Name name = new Name(field);
    return record == null ? element.choice(name) : record.choice(name);
  }

  /// A name that the design has to write, so there is no asking whether it did.
  Name required(String field) {
    Name name = new Name(field);
    return record == null ? element.name(name) : record.name(name);
  }

  Optional<Name> name(String field) {
    return has(field) ? Optional.of(required(field)) : Optional.empty();
  }

  /// Refuses a field written without what it belongs with.
  void only(String field, boolean belongs, String with) {
    if (has(field) && !belongs) {
      throw stop(field, field + " is written, which belongs only with " + with);
    }
  }

  /// A stop at a field of this record, or at a member of the type.
  Refusal stop(String field, String cause) {
    Name name = new Name(field);
    if (record == null) {
      return refusal(cause).at(new StopSubject(type, name));
    }
    String where = "record " + (row + 1) + " of " + member.text() + ": ";
    return refusal(where + cause).at(new StopSubject(type, member, row, name));
  }

  private Refusal refusal(String cause) {
    return new Refusal("The type " + type.text() + " cannot be laid out: " + cause + ".", site);
  }
}
