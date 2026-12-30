package urban_infrastructure;

import static urban_infrastructure.TypeMember.choice;
import static urban_infrastructure.TypeMember.facts;
import static urban_infrastructure.TypeMember.integer;
import static urban_infrastructure.TypeMember.joined;
import static urban_infrastructure.TypeMember.kitPart;
import static urban_infrastructure.TypeMember.kitSection;
import static urban_infrastructure.TypeMember.number;
import static urban_infrastructure.TypeMember.records;
import static urban_infrastructure.TypeMember.required;
import static urban_infrastructure.TypeMember.role;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.ElementKind;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.MemberPresentation.Group;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;

/// The three kinds of structure type, `bridge_type`, `wall_type` and `tunnel_type`, as
/// `docs/types.md` in the repository gives them.
///
/// They are data-only. A type sets no cells, and the solver of a structure reads it. The Engine
/// checks what these declarations say of names, words, types and what is required. The ranges are
/// only advice to editors, so they and every rule between members are the solver's to check.
final class TypeKinds {
  private static final String BLOCKS = "blocks";
  private static final String STATIONS = "stations";
  private static final String BATTER = "out per block down";
  private static final Rational UPRIGHT = new Rational(0, 1);

  private static final Name SHAPE = new Name("shape");
  private static final Name ENDS = new Name("ends");
  private static final Name BODY = new Name("body");
  private static final Name TOP = new Name("top");
  private static final Name FOOT = new Name("foot");
  private static final Name GROUND = new Name("ground");
  private static final Name BORE = new Name("bore");
  private static final Name LINING = new Name("lining");
  private static final Name PORTALS = new Name("portals");
  private static final Name CONDUITS = new Name("conduits");

  private TypeKinds() {}

  static ElementKind bridge() {
    return kind(
        "bridge_type",
        List.of(
            TypeRecords.bridgeSupports(SHAPE),
            TypeRecords.heads(SHAPE),
            TypeRecords.bridgeGuides(SHAPE),
            TypeRecords.points(SHAPE),
            TypeRecords.bridgeSections(SHAPE),
            TypeRecords.bridgeBraces(SHAPE),
            TypeRecords.slots(SHAPE, TypeRecords.GUIDE_OR_SUPPORT),
            integer(
                "max_span",
                facts(
                        "Longest span",
                        "The most stations between two neighboring supports. Left out, there is no"
                            + " limit.")
                    .unit(STATIONS)
                    .group(SHAPE),
                1,
                4096),
            role(
                "abutment",
                facts(
                        "Abutment",
                        "The role of the wall under each end of the deck. Left out, it is the part"
                            + " of the first support.")
                    .group(ENDS)),
            choice(
                "abutments",
                facts("Abutments", "Which ends of the deck stand on an abutment.")
                    .choice("both", "Both", "An abutment at each end.")
                    .choice("start", "Start", "One at the first station. The other end hangs.")
                    .choice("end", "End", "One at the last station. The other end hangs.")
                    .choice("none", "None", "Both ends hang.")
                    .defaultValue("both")
                    .group(ENDS),
                "both",
                "start",
                "end",
                "none"),
            choice(
                "abutment_bearing",
                facts(
                        "Abutment bearing",
                        "What the abutments stand on. Left out, what the first support stands on, or"
                            + " rock.")
                    .choice("rock", "Rock", "Rock, three blocks deep.")
                    .choice("ground", "Ground", "Any rock or soil that does not fall.")
                    .group(ENDS),
                "rock",
                "ground"),
            choice(
                "floating",
                facts("Floating", "Whether parts may stand with no path to the ground.")
                    .choice("no", "No", "Every block connects to something on the ground.")
                    .choice("yes", "Yes", "Blocks may float.")
                    .defaultValue("no")
                    .group(SHAPE),
                "no",
                "yes"),
            integer(
                "clear_over_deck",
                facts(
                        "Clear over the deck",
                        "The blocks over the deck that no guide, brace or support beside it may take."
                            + " 0 for none.")
                    .unit(BLOCKS)
                    .defaultValue(4)
                    .group(SHAPE),
                0,
                384),
            underside(),
            undersideDeep()),
        List.of(new Group(SHAPE, "Shape"), new Group(ENDS, "Ends")));
  }

  private static Declaration underside() {
    return role(
        "underside",
        facts(
                "Underside",
                "The role that covers the deck from below. Left out, the deck is not covered.")
            .group(SHAPE));
  }

  private static Declaration undersideDeep() {
    return integer(
        "underside_deep",
        facts("Underside depth", "How many blocks deep the underside is.")
            .unit(BLOCKS)
            .defaultValue(1)
            .group(SHAPE),
        1,
        16);
  }

  static ElementKind wall() {
    List<Declaration> declarations =
        joined(
            List.of(
                wallBody(),
                wallFoot(),
                wallTop(),
                wallGround(),
                List.of(
                    TypeRecords.wallSupports(SHAPE),
                    TypeRecords.wallGuides(SHAPE),
                    TypeRecords.points(SHAPE),
                    TypeRecords.sections(SHAPE),
                    TypeRecords.braces(SHAPE, TypeRecords.GUIDE_OR_SUPPORT),
                    TypeRecords.slots(SHAPE, TypeRecords.GUIDE_OR_SUPPORT))));
    return kind(
        "wall_type",
        declarations,
        List.of(
            new Group(BODY, "Body"),
            new Group(FOOT, "Footing and ends"),
            new Group(TOP, "Top"),
            new Group(GROUND, "Ground and water"),
            new Group(SHAPE, "Added shape")));
  }

  static ElementKind tunnel() {
    List<Declaration> declarations =
        joined(
            List.of(
                tunnelBore(),
                tunnelLining(),
                tunnelPortals(),
                conduitMembers(),
                List.of(
                    TypeRecords.tunnelGuides(SHAPE),
                    TypeRecords.points(SHAPE),
                    TypeRecords.sections(SHAPE),
                    TypeRecords.braces(SHAPE, TypeRecords.GUIDE),
                    TypeRecords.slots(SHAPE, TypeRecords.GUIDE))));
    return kind(
        "tunnel_type",
        declarations,
        List.of(
            new Group(BORE, "Bore"),
            new Group(LINING, "Lining and ribs"),
            new Group(PORTALS, "Portals"),
            new Group(CONDUITS, "Conduits"),
            new Group(SHAPE, "Added shape")));
  }

  private static ElementKind kind(String name, List<Declaration> declarations, List<Group> groups) {
    return ElementKind.dataOnly(new Name(name), TypeMember.members(declarations))
        .withPresentation(new MemberPresentation.Kind(declarations, groups));
  }

  private static List<Declaration> wallBody() {
    var declarations = new ArrayList<Declaration>();
    declarations.add(
        required(
            role(
                "part",
                facts("Part", "The role of the wall where nothing else says otherwise.")
                    .group(BODY))));
    declarations.add(
        integer(
            "thick",
            facts("Thickness", "How thick the top is.").unit(BLOCKS).defaultValue(2).group(BODY),
            1,
            33));
    declarations.add(
        batter("batter", "Front batter", "How far the front steps out for each block down."));
    declarations.add(
        batter("batter_back", "Back batter", "How far the back steps out for each block down."));
    declarations.add(
        records(
            "courses",
            "Course",
            facts("Courses", "Bands of another role.").group(BODY),
            courses()));
    declarations.add(
        role(
            "coping",
            facts("Coping", "The role of a course on top of the wall. Left out, no coping.")
                .group(BODY)));
    declarations.add(
        integer(
            "coping_out",
            facts("Coping overhang", "How far the coping reaches past the front and the back.")
                .unit(BLOCKS)
                .defaultValue(0)
                .group(BODY),
            0,
            8));
    return declarations;
  }

  private static List<Declaration> wallFoot() {
    var declarations = new ArrayList<Declaration>();
    declarations.add(
        role(
            "footing",
            facts("Footing", "The role of a wider base under the wall. Left out, no footing.")
                .group(FOOT)));
    declarations.add(
        integer(
            "footing_out",
            facts("Footing overhang", "How far the footing reaches past the front and the back.")
                .unit(BLOCKS)
                .defaultValue(1)
                .group(FOOT),
            1,
            16));
    declarations.add(
        integer(
            "footing_deep",
            facts("Footing depth", "How deep the footing is.")
                .unit(BLOCKS)
                .defaultValue(1)
                .group(FOOT),
            1,
            64));
    declarations.add(
        integer(
            "returns",
            facts(
                    "Returns",
                    "How far the wall turns back at an end where the ground behind falls away. 0 is"
                        + " never.")
                .unit(BLOCKS)
                .defaultValue(3)
                .group(FOOT),
            0,
            64));
    declarations.add(
        choice(
            "bearing",
            facts("Stands on", "What the wall goes down to.")
                .choice("rock", "Rock", "Rock three blocks deep.")
                .choice("ground", "Firm ground", "One block of rock or soil that does not fall.")
                .choice("none", "Any ground", "The first ground of any kind.")
                .defaultValue("rock")
                .group(FOOT),
            "rock",
            "ground",
            "none"));
    declarations.add(
        integer(
            "least_courses",
            facts(
                    "Least courses",
                    "The fewest courses the wall has at a station. It goes deeper to reach them.")
                .unit(BLOCKS)
                .defaultValue(3)
                .group(FOOT),
            1,
            384));
    return declarations;
  }

  private static List<Declaration> wallTop() {
    var declarations = new ArrayList<Declaration>();
    declarations.add(
        choice(
            "top",
            facts("Top follows", "What the height of the top follows.")
                .choice("crest", "Ground", "The highest natural ground beside the wall.")
                .choice("line", "Line", "The height of the wall's line.")
                .defaultValue("crest")
                .group(TOP),
            "crest",
            "line"));
    declarations.add(
        integer(
            "top_up",
            facts("Above the ground", "How far the top is above the ground beside it.")
                .unit(BLOCKS)
                .defaultValue(0)
                .appliesWhen(new Name("top"), "crest")
                .group(TOP),
            0,
            384));
    declarations.add(
        integer(
            "top_height",
            facts("Height above the line", "Sets the top from the line and wins over the others.")
                .unit(BLOCKS)
                .group(TOP),
            1,
            384));
    return declarations;
  }

  private static List<Declaration> wallGround() {
    var declarations = new ArrayList<Declaration>();
    declarations.add(
        choice(
            "faces",
            facts("Holds ground", "Whether the wall holds ground.")
                .choice("none", "No", "It stands free.")
                .choice("back", "At its back", "The earthwork beside it slopes away from its back.")
                .defaultValue("none")
                .group(GROUND),
            "none",
            "back"));
    declarations.add(
        choice(
            "holds",
            facts("Holds water", "Whether the wall holds water.")
                .choice("nothing", "No", "Water beside it is not checked.")
                .choice("water", "Yes", "It counts as the bank of the water beside it.")
                .defaultValue("nothing")
                .group(GROUND),
            "nothing",
            "water"));
    return declarations;
  }

  private static List<Declaration> courses() {
    return List.of(
        required(role("part", facts("Part", "The role the band is built of."))),
        integer(
            "deep", facts("Depth", "How many courses it is.").unit(BLOCKS).defaultValue(1), 1, 64),
        choice(
            "from",
            facts("Counted from", "Which end of the wall it is counted from.")
                .choice("top", "Top", "Down from the top.")
                .choice("foot", "Foot", "Up from the foot.")
                .defaultValue("top"),
            "top",
            "foot"),
        integer(
            "offset",
            facts("Offset", "How many courses to leave before it.").unit(BLOCKS).defaultValue(0),
            0,
            384),
        integer(
            "every",
            facts(
                    "Every",
                    "Repeats it, this many courses from one start to the next, more than deep. Left"
                        + " out, it is laid once.")
                .unit(BLOCKS),
            1,
            384));
  }

  private static List<Declaration> tunnelBore() {
    var declarations = new ArrayList<Declaration>();
    declarations.add(
        choice(
            "method",
            facts("Method", "How the tunnel is built.")
                .choice("bored", "Bored", "Through the ground, which stays above it.")
                .choice("covered", "Covered", "In an open cut that is filled again.")
                .choice("either", "Either", "Bored where there is cover enough, else covered.")
                .defaultValue("bored")
                .group(BORE),
            "bored",
            "covered",
            "either"));
    declarations.add(
        integer(
            "clear_width",
            facts(
                    "Clear width",
                    "The width that stays clear. Left out, it is the width of what the tunnel"
                        + " carries.")
                .unit(BLOCKS)
                .group(BORE),
            1,
            65));
    declarations.add(
        integer(
            "clear_height",
            facts("Clear height", "The height that stays clear, across the whole width.")
                .unit(BLOCKS)
                .defaultValue(7)
                .group(BORE),
            2,
            64));
    declarations.add(
        integer(
            "min_cover",
            facts("Least cover", "The least ground over the roof.")
                .unit(BLOCKS)
                .defaultValue(2)
                .group(BORE),
            2,
            384));
    declarations.add(
        integer(
            "max_void",
            facts(
                    "Longest void",
                    "The most stations in a row at which the bore may run through a cave or"
                        + " another void.")
                .unit("stations")
                .defaultValue(32)
                .group(BORE),
            0,
            4096));
    return declarations;
  }

  private static List<Declaration> tunnelLining() {
    var declarations = new ArrayList<Declaration>();
    declarations.add(
        required(
            records(
                "lining",
                "Layer",
                facts("Lining", "The layers around the clear space, from the inside out.")
                    .group(LINING),
                layers())));
    declarations.add(
        role(
            "rib",
            facts("Ribs", "The role of a ring in place of the first layer. Left out, no ribs.")
                .group(LINING)));
    declarations.add(
        integer(
            "rib_every",
            facts("Rib spacing", "The spacing of the ribs.")
                .unit(STATIONS)
                .defaultValue(6)
                .group(LINING),
            2,
            4096));
    declarations.add(
        integer(
            "rib_long",
            facts("Rib length", "How many stations a rib covers, less than its spacing.")
                .unit(STATIONS)
                .defaultValue(1)
                .group(LINING),
            1,
            64));
    return declarations;
  }

  private static List<Declaration> layers() {
    return List.of(
        required(role("part", facts("Part", "The role the layer is built of."))),
        choice(
            "where",
            facts("Covers", "Which sides of the clear space it covers.")
                .choice("all", "All round", "The roof, the walls and the floor.")
                .choice("roof", "Roof", "The roof only.")
                .choice("walls", "Walls", "Both walls only.")
                .choice("floor", "Floor", "The floor only.")
                .defaultValue("all"),
            "all",
            "roof",
            "walls",
            "floor"));
  }

  private static List<Declaration> tunnelPortals() {
    var declarations = new ArrayList<Declaration>();
    declarations.add(
        role(
            "portal",
            facts(
                    "Portal",
                    "The role each portal of a form is built of. Left out, it is the part of the"
                        + " first lining layer.")
                .group(PORTALS)));
    declarations.add(
        choice(
            "portal_form",
            facts("Portal form", "The shape of a portal.")
                .choice("headwall", "Headwall", "A wall across the mouth.")
                .choice("collar", "Collar", "A ring around the mouth, one block longer.")
                .choice("flush", "Flush", "The lining ends at the ground.")
                .defaultValue("headwall")
                .group(PORTALS),
            "headwall",
            "collar",
            "flush"));
    declarations.add(
        integer(
            "portal_up",
            facts("Portal height", "How far a headwall or a collar stands above the roof.")
                .unit(BLOCKS)
                .defaultValue(2)
                .group(PORTALS),
            0,
            64));
    declarations.add(
        integer(
            "portal_out",
            facts("Portal width", "How far it reaches past the lining on each side.")
                .unit(BLOCKS)
                .defaultValue(3)
                .group(PORTALS),
            0,
            64));
    declarations.add(
        kitSection(
            "portal_section",
            facts(
                    "Portal section",
                    "A section of the kit that draws each portal, in place of the role, the form and"
                        + " the sizes above.")
                .group(PORTALS)));
    declarations.add(
        integer(
            "portal_long",
            facts("Portal length", "How many stations a portal section covers at each mouth.")
                .unit(STATIONS)
                .defaultValue(1)
                .group(PORTALS),
            1,
            64));
    return declarations;
  }

  /// What a `conduit` reads of a type and a tunnel does not.
  private static List<Declaration> conduitMembers() {
    var declarations = new ArrayList<Declaration>();
    declarations.add(
        kitSection(
            "section",
            facts(
                    "Section",
                    "The section of the kit that gives the blocks of the lining of a conduit that"
                        + " writes neither section nor clear_width.")
                .group(CONDUITS)));
    declarations.add(
        integer(
            "shaft_size",
            facts("Shaft size", "The width of the clear space of a conduit's shaft, both ways.")
                .unit(BLOCKS)
                .defaultValue(1)
                .group(CONDUITS),
            1,
            5));
    declarations.add(
        kitPart(
            "shaft_cover",
            facts(
                    "Shaft cover",
                    "The part of the kit that closes the top of a shaft. Left out, shaft_cover.")
                .group(CONDUITS)));
    declarations.add(
        kitPart(
            "ladder",
            facts(
                    "Ladder",
                    "The part of the kit that a shaft holds to climb by. Left out, the shaft is"
                        + " empty.")
                .group(CONDUITS)));
    return declarations;
  }

  private static Declaration batter(String name, String label, String description) {
    return number(
        name, facts(label, description).unit(BATTER).defaultValue(UPRIGHT).group(BODY), 0, 1);
  }
}
