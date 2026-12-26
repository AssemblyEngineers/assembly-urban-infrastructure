package urban_infrastructure.authoring;

import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;
import org.assemblyengine.extension.api.RecordValue;

/// What [TypeFields] reads: the members of a type, or the fields of one of its records. It is an
/// element of the design and its records, or the text that a survey proposes for one.
interface TypeSource {
  boolean has(Name name);

  long integer(Name name);

  Rational number(Name name);

  /// The place of the written word among a choice's.
  int choice(Name name);

  Name name(Name name);

  /// How many records a member has.
  int count(Name member);

  /// The fields of one record of a member.
  TypeSource record(Name member, int index);

  /// The members of an element.
  static TypeSource of(Element element) {
    return new TypeSource() {
      @Override
      public boolean has(Name name) {
        return element.has(name);
      }

      @Override
      public long integer(Name name) {
        return element.integer(name);
      }

      @Override
      public Rational number(Name name) {
        return element.number(name);
      }

      @Override
      public int choice(Name name) {
        return element.choice(name);
      }

      @Override
      public Name name(Name name) {
        return element.name(name);
      }

      @Override
      public int count(Name member) {
        return element.count(member);
      }

      @Override
      public TypeSource record(Name member, int index) {
        return of(element.record(member, index));
      }
    };
  }

  /// The fields of a record, which holds no records of its own.
  private static TypeSource of(RecordValue record) {
    return new TypeSource() {
      @Override
      public boolean has(Name name) {
        return record.has(name);
      }

      @Override
      public long integer(Name name) {
        return record.integer(name);
      }

      @Override
      public Rational number(Name name) {
        return record.number(name);
      }

      @Override
      public int choice(Name name) {
        return record.choice(name);
      }

      @Override
      public Name name(Name name) {
        return record.name(name);
      }

      @Override
      public int count(Name member) {
        throw new IllegalStateException("a record of a type holds no records");
      }

      @Override
      public TypeSource record(Name member, int index) {
        throw new IllegalStateException("a record of a type holds no records");
      }
    };
  }
}
