package urban_infrastructure;

import static urban_infrastructure.TypeMember.choice;
import static urban_infrastructure.TypeMember.definesGuide;
import static urban_infrastructure.TypeMember.definesSlot;
import static urban_infrastructure.TypeMember.facts;
import static urban_infrastructure.TypeMember.integer;
import static urban_infrastructure.TypeMember.joined;
import static urban_infrastructure.TypeMember.kitBrace;
import static urban_infrastructure.TypeMember.kitSection;
import static urban_infrastructure.TypeMember.number;
import static urban_infrastructure.TypeMember.records;
import static urban_infrastructure.TypeMember.refersToGuide;
import static urban_infrastructure.TypeMember.required;
import static urban_infrastructure.TypeMember.role;

import java.util.ArrayList;
import java.util.List;
import org.assemblyengine.extension.api.MemberPresentation;
import org.assemblyengine.extension.api.MemberPresentation.Declaration;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.Rational;

/// The records that bridge, wall and tunnel types share: supports, guides, sections, braces and
/// slots. `docs/types.md` in the repository gives the meaning of each field.
final class TypeRecords {
  private static final String BLOCKS = "blocks";
  private static final String STATIONS = "stations";
  private static final String OF_THE_LENGTH = "of the length";

  /// What braces and slots of a bridge or a wall can follow.
  static final String GUIDE_OR_SUPPORT = "guide or support";

  /// What they can follow in a tunnel, which has no supports.
  static final String GUIDE = "guide";

  private static final Rational NONE = new Rational(0, 1);
  private static final long MAX_ACROSS = 64;
  private static final long MAX_UP = 384;
  private static final long MAX_SPACING = 4096;
  private static final long MAX_REACH = 16;

  private TypeRecords() {}

  /// The supports of a bridge, which can carry a cap under its deck.
  static Declaration bridgeSupports(Name group) {
    var cap = new ArrayList<Declaration>();
    cap.add(role("cap", facts("Cap", "The role of a beam across the top. Left out, no cap.")));
    cap.add(
        integer(
            "cap_deep",
            facts("Cap depth", "How deep the cap is.").unit(BLOCKS).defaultValue(1),
            1,
            64));
    cap.add(
        integer(
            "cap_out",
            facts("Cap overhang", "How far the cap reaches past the deck on each side.")
                .unit(BLOCKS)
                .defaultValue(0),
            0,
            64));
    List<Declaration> fields =
        joined(
            List.of(
                supportPlaces(),
                supportShape(
                    "The guide it holds up. Left out, it holds up the structure.",
                    "How far its top is above what it holds. 0 ends directly under it."),
                cap,
                supportFooting(),
                supportGround()));
    return supports("What holds the bridge up.", group, fields);
  }

  /// The supports of a wall, which are buttresses and piers beside it.
  static Declaration wallSupports(Name group) {
    List<Declaration> fields =
        joined(
            List.of(
                supportPlaces(),
                supportShape(
                    "The guide it holds up. Left out, its top is counted from the wall's.",
                    "How far its top is above the wall's, 0 being level with it. With to, 0 ends"
                        + " directly under the guide."),
                supportFooting()));
    return supports("Buttresses and piers beside the wall.", group, fields);
  }

  /// The guides of a bridge, which can repeat in each span.
  static Declaration bridgeGuides(Name group) {
    Declaration over =
        choice(
            "over",
            facts("Runs over", "Whether it runs once, or once in each span.")
                .choice("structure", "Structure", "Once along the whole structure.")
                .choice(
                    "span",
                    "Each span",
                    "Once in each span. The type then has exactly one support with every.")
                .defaultValue("structure"),
            "structure",
            "span");
    MemberPresentation.Builder base =
        base()
            .choice("deck", "Deck", "The surface block of the deck.")
            .choice("soffit", "Soffit", "The lowest cell of the deck. -1 is directly under it.")
            .defaultValue("deck");
    return guides(choice("base", base, "deck", "soffit"), List.of(over), group);
  }

  /// The guides of a wall.
  static Declaration wallGuides(Name group) {
    MemberPresentation.Builder base =
        base()
            .choice("top", "Top", "The highest block of the wall, not counting its coping.")
            .choice(
                "foot", "Foot", "The lowest block of the wall's front, not counting its footing.")
            .defaultValue("top");
    return guides(choice("base", base, "top", "foot"), List.of(), group);
  }

  /// The guides of a tunnel.
  static Declaration tunnelGuides(Name group) {
    MemberPresentation.Builder base =
        base()
            .choice("floor", "Floor", "The lowest clear cell.")
            .choice("crown", "Crown", "The highest clear cell.")
            .defaultValue("floor");
    return guides(choice("base", base, "floor", "crown"), List.of(), group);
  }

  /// The steps of the tops of supports. A record cannot hold records, so they are a member of the
  /// type, and each names its support.
  static Declaration heads(Name group) {
    var fields = new ArrayList<Declaration>();
    fields.add(
        required(
            refersToGuide("support", facts("Support", "The support whose top it is part of."))));
    fields.add(required(role("part", facts("Part", "The role the step is built of."))));
    fields.add(
        integer("deep", facts("Depth", "How deep it is.").unit(BLOCKS).defaultValue(1), 1, 64));
    fields.add(
        integer(
            "out",
            facts("Reach", "How far it reaches past the column on all sides.")
                .unit(BLOCKS)
                .defaultValue(1),
            0,
            MAX_REACH));
    fields.add(reach("along", "Along", "The reach along the line alone."));
    fields.add(
        reach(
            "outward",
            "Outward",
            "The reach across the line, on the side that the way across counts for the leg."));
    fields.add(reach("inward", "Inward", "The reach across the line, on the other side."));
    fields.add(role("edge", facts("Edge", "The role of the blocks at its rim, such as stairs.")));
    fields.add(role("corner", facts("Corner", "The role of the blocks where two rims meet.")));
    return records(
        "heads",
        "Head",
        facts("Heads", "Steps that shape the tops of supports, each support's from the top down.")
            .group(group),
        fields);
  }

  private static Declaration reach(String name, String label, String description) {
    return integer(
        name, facts(label, description + " Left out, it is out.").unit(BLOCKS), 0, MAX_REACH);
  }

  /// The points that guides go through. A record cannot hold records, so they are a member of the
  /// type, and each names its guide.
  static Declaration points(Name group) {
    var fields = new ArrayList<Declaration>();
    fields.add(required(refersToGuide("guide", facts("Guide", "The guide that goes through it."))));
    fields.add(
        required(
            number(
                "at",
                facts("At", "Where it is, as a fraction of the guide's own stretch.")
                    .unit("of the stretch"),
                0,
                1)));
    fields.add(up("up", "Height", "The height there, added to the guide's up."));
    fields.add(share("share", "Share", "Adds this share of the length to up."));
    fields.add(across("across", "Across", "Moves the guide across there, outward on a side."));
    return records(
        "points",
        "Point",
        facts("Points", "The points that guides go through, in the order each guide passes them.")
            .group(group),
        fields);
  }

  /// Kit sections, or single blocks, drawn along guides.
  static Declaration sections(Name group) {
    return sections(group, sectionFields());
  }

  /// The sections of a bridge, which can also reach into its deck.
  static Declaration bridgeSections(Name group) {
    var fields = sectionFields();
    fields.add(
        choice(
            "into_deck",
            facts("Into the deck", "Whether it takes the place of the deck under its surface.")
                .choice("no", "No", "The deck keeps every cell it has.")
                .choice("yes", "Yes", "Takes the deck's cells below the surface where it reaches.")
                .defaultValue("no"),
            "no",
            "yes"));
    return sections(group, fields);
  }

  private static List<Declaration> sectionFields() {
    var fields = new ArrayList<Declaration>();
    fields.add(
        kitSection(
            "section",
            facts("Section", "The section of the kit to draw. Give section or part, not both.")));
    fields.add(
        role(
            "part",
            facts(
                "Part",
                "The role of one block to draw, such as a light. Give section or part, not"
                    + " both.")));
    fields.add(follows("The guide that the section's at cell, or the block, lies on."));
    fields.add(across("across", "Across", "Moves it across, outward for a guide on a side."));
    fields.add(up("up", "Up", "Moves it up."));
    fields.add(
        integer(
            "every",
            facts("Every", "Draws it only at this spacing. Left out, it is drawn at every station.")
                .unit(STATIONS),
            1,
            MAX_SPACING));
    fields.add(spacing());
    fields.add(firstStation());
    fields.add(
        integer(
            "long",
            facts("Length", "How many stations each one covers when it has every.")
                .unit(STATIONS)
                .defaultValue(1),
            1,
            64));
    return fields;
  }

  private static Declaration sections(Name group, List<Declaration> fields) {
    return records(
        "sections",
        "Section",
        facts("Sections", "Kit sections and single blocks drawn along guides.").group(group),
        fields);
  }

  /// Straight members between two guides or supports.
  ///
  /// @param ends what a brace can run between in this kind, [#GUIDE_OR_SUPPORT] or [#GUIDE]
  static Declaration braces(Name group, String ends) {
    return braces(group, ends, List.of());
  }

  /// The braces of a bridge, which can be held to pass high over the deck.
  static Declaration bridgeBraces(Name group) {
    Declaration clear =
        integer(
            "clear_over_deck",
            facts(
                    "Clear over the deck",
                    "Leaves out a line that would leave fewer clear blocks than this above the deck."
                        + " Lines under the deck are laid. Left out, every line is laid, and one"
                        + " beside the deck is held to the type's clear_over_deck.")
                .unit(BLOCKS),
            0,
            MAX_UP);
    return braces(group, GUIDE_OR_SUPPORT, List.of(clear));
  }

  /// @param only the fields that come after the shared ones in one kind alone
  private static Declaration braces(Name group, String ends, List<Declaration> only) {
    List<Declaration> fields = joined(List.of(braceEnds(ends), bracePlaces(ends), only));
    return records(
        "braces",
        "Brace",
        facts("Braces", "Straight members from one " + ends + " to another.").group(group),
        fields);
  }

  /// Rows of places that other elements bind to.
  ///
  /// @param line what a slot can run along in this kind, [#GUIDE_OR_SUPPORT] or [#GUIDE]
  static Declaration slots(Name group, String line) {
    var fields = new ArrayList<Declaration>();
    fields.add(required(definesSlot("name", facts("Name", "What a fixture calls the slot."))));
    fields.add(follows("The " + line + " it runs along."));
    fields.add(across("across", "Across", "Moves it across, outward for a guide on a side."));
    fields.add(up("up", "Up", "Moves it up. 1 is on top of the guide."));
    fields.add(
        integer(
            "every",
            facts(
                    "Every",
                    "The spacing of its places, counted from the start of the line unless spacing is"
                        + " given.")
                .unit(STATIONS)
                .defaultValue(1),
            1,
            MAX_SPACING));
    fields.add(
        choice(
            "spacing",
            facts("Spacing", "How every is laid out over the structure.")
                .choice("even", "Even", "A whole number of equal bays, the same from either end.")
                .choice("fixed", "Fixed", "Exactly every, counted from the start."),
            "even",
            "fixed"));
    fields.add(firstStation());
    return records(
        "slots",
        "Slot",
        facts("Slots", "Rows of places where other elements can stand.").group(group),
        fields);
  }

  private static Declaration supports(String description, Name group, List<Declaration> fields) {
    return records("supports", "Support", facts("Supports", description).group(group), fields);
  }

  /// What a support is called and built of, and where along the line it stands.
  private static List<Declaration> supportPlaces() {
    var fields = new ArrayList<Declaration>();
    fields.add(definesGuide("name", facts("Name", "A name for braces and slots to use.")));
    fields.add(required(role("part", facts("Part", "The role the column is built of."))));
    fields.add(
        integer(
            "every",
            facts(
                    "Every",
                    "Repeats it at about this many stations, from middle to middle. Give every or"
                        + " at, not both.")
                .unit(STATIONS),
            1,
            MAX_SPACING));
    fields.add(spacing());
    fields.add(firstStation());
    fields.add(
        number(
            "at",
            facts(
                    "At",
                    "Stands it once, at this fraction of the structure. Give every or at, not"
                        + " both.")
                .unit(OF_THE_LENGTH),
            0,
            1));
    fields.add(
        integer(
            "least",
            facts(
                    "Closest spacing",
                    "The closest two repeated supports may come, at most every. Left out, it is"
                        + " half of every, rounded up.")
                .unit(STATIONS),
            1,
            MAX_SPACING));
    fields.add(
        integer(
            "within",
            facts("May move", "How far a support with at may move either way to find ground.")
                .unit(STATIONS)
                .defaultValue(4),
            0,
            MAX_SPACING));
    return fields;
  }

  /// How thick a support is, where across the line it stands and how high it reaches.
  ///
  /// @param to the help of `to`, which says what the support holds without it
  /// @param rise the help of `rise`, which counts from another place on a wall than on a bridge
  private static List<Declaration> supportShape(String to, String rise) {
    var fields = new ArrayList<Declaration>();
    fields.add(
        integer(
            "long",
            facts("Length", "How thick it is along the line.").unit(STATIONS).defaultValue(2),
            1,
            64));
    fields.add(
        integer(
            "wide",
            facts("Width", "How thick it is across the line.").unit(BLOCKS).defaultValue(2),
            1,
            33));
    fields.add(side("Which side it stands on.", "Two legs, one on each side."));
    fields.add(across("across", "Across", "Where it stands across the line."));
    fields.add(refersToGuide("to", facts("Up to", to)));
    fields.add(up("rise", "Rise", rise));
    fields.add(
        share("share_rise", "Rise share", "Adds this share of the structure's length to rise."));
    return fields;
  }

  /// What a bridge's support stands on.
  private static List<Declaration> supportGround() {
    var fields = new ArrayList<Declaration>();
    fields.add(
        choice(
            "bearing",
            facts("Bearing", "What its legs stand on.")
                .choice("rock", "Rock", "Rock, three blocks deep.")
                .choice("ground", "Ground", "Any rock or soil that does not fall.")
                .choice("none", "None", "Nothing: its legs end in the air after down blocks.")
                .defaultValue("rock"),
            "rock",
            "ground",
            "none"));
    fields.add(
        integer(
            "down",
            facts(
                    "Down",
                    "With no bearing, how many blocks a leg reaches from its top. It ends sooner on"
                        + " the ground.")
                .unit(BLOCKS),
            1,
            MAX_UP));
    return fields;
  }

  private static List<Declaration> supportFooting() {
    var fields = new ArrayList<Declaration>();
    fields.add(
        role(
            "footing",
            facts("Footing", "The role of a wider base under each column. Left out, no footing.")));
    fields.add(
        integer(
            "footing_out",
            facts("Footing overhang", "How far the footing reaches past the column all round.")
                .unit(BLOCKS)
                .defaultValue(1),
            1,
            16));
    fields.add(
        integer(
            "footing_deep",
            facts("Footing depth", "How deep the footing is.").unit(BLOCKS).defaultValue(1),
            1,
            64));
    return fields;
  }

  /// The guides of a kind.
  ///
  /// @param base what heights count from, which each kind has its own words for
  /// @param over the fields that come after it in this kind alone
  private static Declaration guides(Declaration base, List<Declaration> over, Name group) {
    var fields = new ArrayList<Declaration>();
    fields.add(
        required(
            definesGuide("name", facts("Name", "What the other records of the type call it."))));
    fields.add(side("Which side it runs on.", "Two guides, one on each side."));
    fields.add(across("across", "Across", "Where it runs across the line."));
    fields.add(base);
    for (Declaration field : over) {
      fields.add(field);
    }
    fields.add(
        number(
            "from",
            facts("From", "The fraction where it starts, below to.")
                .unit(OF_THE_LENGTH)
                .defaultValue(NONE),
            0,
            1));
    fields.add(
        number(
            "to",
            facts("To", "The fraction where it ends.")
                .unit(OF_THE_LENGTH)
                .defaultValue(new Rational(1, 1)),
            0,
            1));
    for (Declaration height : guideHeights()) {
      fields.add(height);
    }
    fields.add(
        choice(
            "join",
            facts("Joined by", "How its points are joined. Only a guide with points has it.")
                .choice("straight", "Straight", "A straight piece from each point to the next.")
                .choice("steps", "Steps", "Each point holds up to the next one.")
                .choice("smooth", "Smooth", "A curve through all the points.")
                .defaultValue("straight"),
            "straight",
            "steps",
            "smooth"));
    fields.add(
        role("part", facts("Part", "The role it is built of. Left out, it is only a line.")));
    fields.add(
        integer("wide", facts("Width", "How wide it is.").unit(BLOCKS).defaultValue(1), 1, 33));
    fields.add(
        integer(
            "deep",
            facts("Depth", "How deep it is, down from its height.").unit(BLOCKS).defaultValue(1),
            1,
            64));
    return records(
        "guides",
        "Guide",
        facts("Guides", "Named lines along the structure, built or only for others to use.")
            .group(group),
        fields);
  }

  private static List<Declaration> guideHeights() {
    var fields = new ArrayList<Declaration>();
    fields.add(up("up", "Height at the start", "Its height where it starts."));
    fields.add(
        integer(
            "up_middle",
            facts(
                    "Height in the middle",
                    "Makes it a parabola through its ends and this height. Left out, with no"
                        + " middle share, it is straight.")
                .unit(BLOCKS),
            -MAX_UP,
            MAX_UP));
    fields.add(
        integer(
            "up_end",
            facts("Height at the end", "Its height where it ends. Left out, it is up.")
                .unit(BLOCKS),
            -MAX_UP,
            MAX_UP));
    fields.add(share("share", "Start share", "Adds this share of the length to up."));
    fields.add(
        share("share_middle", "Middle share", "Adds this share of the length to up_middle."));
    fields.add(
        number(
            "share_end",
            facts("End share", "Adds this share of the length to up_end. Left out, it is share.")
                .unit(OF_THE_LENGTH),
            -4,
            4));
    return fields;
  }

  private static List<Declaration> braceEnds(String ends) {
    var fields = new ArrayList<Declaration>();
    fields.add(
        required(kitBrace("brace", facts("Brace", "The brace of the kit that gives its blocks."))));
    fields.add(
        kitBrace(
            "joint",
            facts(
                "Joint",
                "The brace of the kit whose blocks close its lines where two meet at an edge or a"
                    + " corner. Left out, the lines are laid as they are.")));
    fields.add(required(refersToGuide("from", facts("From", "The " + ends + " it starts at."))));
    fields.add(required(refersToGuide("to", facts("To", "The " + ends + " it ends at."))));
    fields.add(across("from_across", "Start across", "Moves its start across, outward on a side."));
    fields.add(across("to_across", "End across", "Moves its end across, outward on a side."));
    fields.add(up("from_up", "Start up", "Moves its start up."));
    fields.add(up("to_up", "End up", "Moves its end up."));
    fields.add(
        choice(
            "to_side",
            facts("Ends on", "Which side it ends on.")
                .choice("same", "Same side", "The side it starts on.")
                .choice("opposite", "Opposite side", "Laid once, from the left to the right.")
                .defaultValue("same"),
            "same",
            "opposite"));
    return fields;
  }

  private static List<Declaration> bracePlaces(String ends) {
    String once =
        ends.equals(GUIDE)
            ? "Give every or at, not both."
            : "Give every or at, or neither for one laid once from a support.";
    var fields = new ArrayList<Declaration>();
    fields.add(
        integer(
            "every",
            facts("Every", "Repeats it at this spacing. " + once).unit(STATIONS),
            1,
            MAX_SPACING));
    fields.add(spacing());
    fields.add(
        integer(
            "start",
            facts("Leave out", "How many places to leave out, counted from the ends.")
                .defaultValue(0),
            0,
            MAX_SPACING));
    fields.add(
        number(
            "step",
            facts("Step", "How many places along it ends. It can be a fraction.")
                .defaultValue(NONE),
            -64,
            64));
    fields.add(
        number(
            "at",
            facts("At", "Lays it once, at this fraction. " + once).unit(OF_THE_LENGTH),
            0,
            1));
    fields.add(
        number(
            "reach",
            facts("Reach", "How much of the length along it ends, back when below 0.")
                .unit(OF_THE_LENGTH)
                .defaultValue(NONE),
            -1,
            1));
    fields.add(
        choice(
            "where",
            facts("Where", "Lays it only where its start is higher or lower than its end.")
                .choice("any", "Anywhere", "Wherever both ends are.")
                .choice("above", "Start above end", "Only where it starts higher than it ends.")
                .choice("below", "Start below end", "Only where it starts lower than it ends.")
                .defaultValue("any"),
            "any",
            "above",
            "below"));
    return fields;
  }

  /// Where the first of a fixed spacing stands, for supports and sections.
  private static Declaration firstStation() {
    return integer(
        "start",
        facts(
                "First station",
                "With spacing = fixed, the station of the first one's middle, counted from the first"
                    + " station of the structure.")
            .unit(STATIONS)
            .defaultValue(0),
        0,
        MAX_SPACING);
  }

  /// How `every` is laid out, for supports, sections and braces.
  private static Declaration spacing() {
    return choice(
        "spacing",
        facts("Spacing", "How every is laid out.")
            .choice("even", "Even", "A whole number of equal bays, the same from either end.")
            .choice("fixed", "Fixed", "Exactly every, counted from the start.")
            .defaultValue("even"),
        "even",
        "fixed");
  }

  private static MemberPresentation.Builder base() {
    return facts("Heights from", "What its heights count from.");
  }

  private static Declaration follows(String description) {
    return required(refersToGuide("follows", facts("Follows", description)));
  }

  private static Declaration side(String description, String both) {
    return choice(
        "side",
        facts("Side", description)
            .choice("center", "Center", "Counted from the line, to the right.")
            .choice("left", "Left", "Counted outward from the left edge.")
            .choice("right", "Right", "Counted outward from the right edge.")
            .choice("both", "Both sides", both)
            .defaultValue("center"),
        "center",
        "left",
        "right",
        "both");
  }

  private static Declaration across(String name, String label, String description) {
    return integer(
        name, facts(label, description).unit(BLOCKS).defaultValue(0), -MAX_ACROSS, MAX_ACROSS);
  }

  private static Declaration up(String name, String label, String description) {
    return integer(name, facts(label, description).unit(BLOCKS).defaultValue(0), -MAX_UP, MAX_UP);
  }

  private static Declaration share(String name, String label, String description) {
    return number(name, facts(label, description).unit(OF_THE_LENGTH).defaultValue(NONE), -4, 4);
  }
}
