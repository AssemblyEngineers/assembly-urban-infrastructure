package urban_infrastructure;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;

/// Makes the declarations of the members and record fields of a structure type.
///
/// Each is optional unless [#required] makes it otherwise. A range here is only advice to editors,
/// since the Engine enforces none, so the solver that reads a type checks it again.
final class TypeMember {
  /// The scope that guides and supports share, so that a brace can run from either.
  private static final Name GUIDE = new Name("guide");

  private static final Name SLOT = new Name("slot");
  private static final Name ROLE = new Name("role");
  private static final Name BRACE = new Name("brace");
  private static final Name SECTION = new Name("section");
  private static final Name PART = new Name("part");

  private TypeMember() {}

  static MemberPresentation.Builder facts(String label, String description) {
    return MemberPresentation.builder().label(label).description(description);
  }

  static Declaration integer(
      String name, MemberPresentation.Builder facts, long minimum, long maximum) {
    return Member.optional(new Name(name), Member.Type.INTEGER)
        .withPresentation(facts.minimum(minimum).maximum(maximum).build());
  }

  static Declaration number(
      String name, MemberPresentation.Builder facts, long minimum, long maximum) {
    return Member.optional(new Name(name), Member.Type.NUMBER)
        .withPresentation(
            facts.minimum(new Rational(minimum, 1)).maximum(new Rational(maximum, 1)).build());
  }

  static Declaration choice(String name, MemberPresentation.Builder facts, String... words) {
    return Member.optional(Member.choice(new Name(name), words)).withPresentation(facts.build());
  }

  /// A name this type gives to one of its guides or supports.
  static Declaration definesGuide(String name, MemberPresentation.Builder facts) {
    return Member.optional(Member.definesName(new Name(name), GUIDE))
        .withPresentation(facts.build());
  }

  /// A name of a guide or a support that this type defines.
  static Declaration refersToGuide(String name, MemberPresentation.Builder facts) {
    return Member.optional(Member.refersToName(new Name(name), GUIDE))
        .withPresentation(facts.build());
  }

  /// A name this type gives to one of its slots.
  static Declaration definesSlot(String name, MemberPresentation.Builder facts) {
    return Member.optional(Member.definesName(new Name(name), SLOT))
        .withPresentation(facts.build());
  }

  /// The name of a role of the kit. Names of the kit are open: each structure picks its own kit, so
  /// only the solver can look them up.
  static Declaration role(String name, MemberPresentation.Builder facts) {
    return open(name, ROLE, facts);
  }

  /// The name of a brace of the kit.
  static Declaration kitBrace(String name, MemberPresentation.Builder facts) {
    return open(name, BRACE, facts);
  }

  /// The name of a section of the kit.
  static Declaration kitSection(String name, MemberPresentation.Builder facts) {
    return open(name, SECTION, facts);
  }

  /// A member that names a part of the kit.
  static Declaration kitPart(String name, MemberPresentation.Builder facts) {
    return open(name, PART, facts);
  }

  /// A list of records.
  ///
  /// @param singular what an editor calls one record
  static Declaration records(
      String name, String singular, MemberPresentation.Builder facts, List<Declaration> fields) {
    var member =
        new Member(
            new Name(name),
            Member.Type.RECORDS,
            Member.Presence.OPTIONAL,
            List.of(),
            members(fields));
    return new Declaration(member, facts.singular(singular).build(), fields);
  }

  /// The same declaration, which a design has to write.
  static Declaration required(Declaration declaration) {
    Member member = declaration.member();
    var written =
        new Member(
            member.name(),
            member.type(),
            Member.Presence.REQUIRED,
            member.choices(),
            member.fields(),
            member.dataFileKind(),
            member.peerArea(),
            member.names());
    return new Declaration(written, declaration.facts(), declaration.fields());
  }

  /// Several lists as one, in order. The Engine lets a component's engine part add only one element
  /// at a time to a list.
  static List<Declaration> joined(List<List<Declaration>> parts) {
    var declarations = new ArrayList<Declaration>();
    for (List<Declaration> part : parts) {
      for (Declaration declaration : part) {
        declarations.add(declaration);
      }
    }
    return declarations;
  }

  /// The members alone, in the order of the declarations.
  static List<Member> members(List<Declaration> declarations) {
    var members = new ArrayList<Member>();
    for (Declaration declaration : declarations) {
      members.add(declaration.member());
    }
    return members;
  }

  private static Declaration open(String name, Name scope, MemberPresentation.Builder facts) {
    return Member.optional(Member.openName(new Name(name), scope)).withPresentation(facts.build());
  }
}
