package urban_infrastructure.authoring;

import earthworks.authoring.Refusal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import org.assemblyengine.authoring.api.Problem;
import org.assemblyengine.authoring.api.StopSubject;
import org.assemblyengine.extension.api.Element;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.Box;
import org.jspecify.annotations.Nullable;
import urban_infrastructure.StructureMembers;

/// Reads a type element and checks what the Engine cannot: ranges, which fields belong together and
/// names that have to differ. `docs/types.md` lists the stops under "The structure and its type". A
/// name that the kit lacks and a span that is too long are found by the layout.
final class TypeReader {
  private static final long UP = 384;
  private static final long ACROSS = 64;
  private static final long SPACING = 4096;

  /// The most points of one guide, and of the `points` of a type, which has 64 guides at most.
  private static final int POINTS = 64;

  private static final int ALL_POINTS = 64 * POINTS;

  /// The most heads of one support, and of the `heads` of a type.
  private static final int HEADS = 64;

  private static final int ALL_HEADS = 64 * HEADS;

  /// The farthest a step of a head reaches past its column.
  private static final long REACH = 16;

  private TypeReader() {}

  static TypeSpec read(Problem problem, Name name, StructureType.Kind kind) {
    return read(problem, problem.named(name), name, kind);
  }

  /// [#read] of a type element that the caller found, such as the type of another element of the
  /// site.
  static TypeSpec read(Problem problem, Element element, Name name, StructureType.Kind kind) {
    requireKind(problem, element, name, kind);
    return read(TypeFields.of(problem.bounds(), name, element), name, kind);
  }

  /// The same for a type that is no element of the design yet, as a survey proposes one.
  static TypeSpec read(TypeFields type, Name name, StructureType.Kind kind) {
    TypeSpec.@Nullable Wall wall = kind == StructureType.Kind.WALL ? wall(type) : null;
    TypeSpec.@Nullable Tunnel tunnel = kind == StructureType.Kind.TUNNEL ? tunnel(type) : null;
    List<TypeSpec.Support> supports =
        kind == StructureType.Kind.TUNNEL ? List.of() : supports(type, kind);
    List<TypeSpec.Guide> guides = guides(type, kind, supports);
    boolean bridge = kind == StructureType.Kind.BRIDGE;
    OptionalLong maxSpan = OptionalLong.empty();
    Optional<Name> abutment = Optional.empty();
    TypeSpec.Ends abutments = TypeSpec.Ends.BOTH;
    Supports.Bearing abutmentBearing = Supports.Bearing.ROCK;
    Optional<Name> underside = Optional.empty();
    long undersideDeep = 1;
    if (bridge) {
      maxSpan = type.integer("max_span", 1, SPACING);
      abutments = TypeSpec.Ends.values()[type.choice("abutments", 0)];
      abutment = abutment(type, supports, abutments);
      abutmentBearing = abutmentBearing(type, supports, abutments);
      underside = type.name("underside");
      type.only("underside_deep", underside.isPresent(), "underside");
      undersideDeep = type.integer("underside_deep", 1, 1, 16);
    }

    var spec =
        new TypeSpec(
            name,
            kind,
            supports,
            guides,
            sections(type, bridge),
            braces(type, kind),
            slots(type),
            maxSpan,
            abutment,
            abutments,
            abutmentBearing,
            bridge && type.choice("floating", 0) == 1,
            bridge ? type.integer("clear_over_deck", 4, 0, UP) : 4,
            underside,
            undersideDeep,
            wall,
            tunnel);
    requireBraceEnds(type, spec);
    requireHeldGuides(type, spec);
    requireDistinctNames(type.site(), spec);
    return spec;
  }

  /// The role of a bridge type's abutments: `abutment`, or the first support's part.
  private static Optional<Name> abutment(
      TypeFields type, List<TypeSpec.Support> supports, TypeSpec.Ends ends) {
    type.only("abutment", ends != TypeSpec.Ends.NONE, "a type that has abutments");
    if (ends == TypeSpec.Ends.NONE) {
      return Optional.empty();
    }
    Optional<Name> abutment =
        type.name("abutment").or(() -> supports.stream().findFirst().map(s -> s.part()));
    if (abutment.isEmpty()) {
      throw type.stop("abutment", "it has no supports, so abutment has to be written");
    }
    return abutment;
  }

  /// What a bridge type's abutments stand on: `abutment_bearing`, or what the first support stands
  /// on where that is something.
  private static Supports.Bearing abutmentBearing(
      TypeFields type, List<TypeSpec.Support> supports, TypeSpec.Ends ends) {
    type.only("abutment_bearing", ends != TypeSpec.Ends.NONE, "a type that has abutments");
    Supports.Bearing first =
        supports.isEmpty() || supports.getFirst().bearing() == Supports.Bearing.NONE
            ? Supports.Bearing.ROCK
            : supports.getFirst().bearing();
    return Supports.Bearing.values()[type.choice("abutment_bearing", first.ordinal())];
  }

  /// A kind declares a member that the other two do not, and asking for one that an element does
  /// not declare is refused by the Engine.
  private static void requireKind(
      Problem problem, Element element, Name name, StructureType.Kind kind) {
    String marker =
        switch (kind) {
          case BRIDGE -> "max_span";
          case WALL -> "thick";
          case TUNNEL -> "rib";
        };
    try {
      element.has(new Name(marker));
    } catch (IllegalArgumentException undeclared) {
      String wanted = kind.name().toLowerCase(java.util.Locale.ROOT) + "_type";
      var refusal =
          new Refusal(
              "The element " + name.text() + ", named as a type, is not a " + wanted + ".",
              problem.bounds());
      // The Engine fails a solve whose stop names a member that the element does not have.
      if (namedByTypeMember(problem.element(), name)) {
        refusal.at(new StopSubject(problem.element().name(), StructureMembers.TYPE.name()));
      }
      throw refusal;
    }
  }

  private static boolean namedByTypeMember(Element element, Name type) {
    try {
      return element.elementOrDefault(StructureMembers.TYPE).equals(type);
    } catch (IllegalArgumentException noSuchMember) {
      return false;
    }
  }

  // Records

  private static List<TypeSpec.Support> supports(TypeFields type, StructureType.Kind kind) {
    var supports = new ArrayList<TypeSpec.Support>();
    boolean bridge = kind == StructureType.Kind.BRIDGE;
    int count = type.count("supports");
    Map<Name, List<TypeSpec.Head>> heads = bridge ? heads(type, count) : Map.of();
    for (int i = 0; i < count; i++) {
      TypeFields fields = type.record("supports", i);
      List<TypeSpec.Head> own =
          fields.name("name").map(name -> heads.getOrDefault(name, List.of())).orElse(List.of());
      supports.add(support(fields, bridge, own));
    }
    return supports;
  }

  /// The heads of each support that has any, in the order they are written.
  private static Map<Name, List<TypeSpec.Head>> heads(TypeFields type, int supports) {
    Set<Name> names = new HashSet<>();
    for (int i = 0; i < supports; i++) {
      type.record("supports", i).name("name").ifPresent(names::add);
    }

    var heads = new HashMap<Name, List<TypeSpec.Head>>();
    int count = type.count("heads", ALL_HEADS);
    for (int i = 0; i < count; i++) {
      TypeFields fields = type.record("heads", i);
      Name support = fields.required("support");
      if (!names.contains(support)) {
        throw fields.stop("support", "support is " + support.text() + ", which is not a support");
      }
      List<TypeSpec.Head> own = heads.computeIfAbsent(support, _ -> new ArrayList<>());
      if (own.size() == HEADS) {
        throw fields.stop("support", "support " + support.text() + " has more than 64 heads");
      }
      long out = fields.integer("out", 1, 0, REACH);
      own.add(
          new TypeSpec.Head(
              i,
              fields.required("part"),
              fields.name("edge"),
              fields.name("corner"),
              fields.integer("deep", 1, 1, 64),
              fields.integer("along", out, 0, REACH),
              fields.integer("outward", out, 0, REACH),
              fields.integer("inward", out, 0, REACH)));
    }
    return heads;
  }

  private static TypeSpec.Support support(
      TypeFields fields, boolean bridge, List<TypeSpec.Head> heads) {
    long every = fields.integer("every", 0, 1, SPACING);
    @Nullable Ratio at = fields.number("at", 0, 1);
    requirePlaces(fields, every, at);
    long least = every == 0 ? 0 : fields.integer("least", (every + 1) / 2, 1, every);

    Optional<Name> to = fields.name("to");
    long rise = fields.integer("rise", 0, -UP, UP);
    Ratio shareRise = fields.number("share_rise", -4, 4, Ratio.ZERO);
    boolean hasRise = rise != 0 || shareRise.compareTo(Ratio.ZERO) != 0;

    Optional<Name> cap = Optional.empty();
    long capDeep = 1;
    long capOut = 0;
    if (bridge) {
      cap = fields.name("cap");
      fields.only("cap_deep", cap.isPresent(), "cap");
      fields.only("cap_out", cap.isPresent(), "cap");
      fields.only("cap", to.isEmpty() && !hasRise, "a support with neither to nor a rise");
      capDeep = fields.integer("cap_deep", 1, 1, 64);
      capOut = fields.integer("cap_out", 0, 0, 64);
    }
    Optional<Name> footing = fields.name("footing");
    fields.only("footing_out", footing.isPresent(), "footing");
    fields.only("footing_deep", footing.isPresent(), "footing");

    Supports.Bearing bearing = Supports.Bearing.ROCK;
    long down = 0;
    if (bridge) {
      bearing = Supports.Bearing.values()[fields.choice("bearing", 0)];
      fields.only("down", bearing == Supports.Bearing.NONE, "bearing = none");
      if (bearing == Supports.Bearing.NONE && !fields.has("down")) {
        throw fields.stop("down", "bearing = none needs down, how far a leg reaches");
      }
      down = fields.integer("down", 0, 1, UP);
    }

    return new TypeSpec.Support(
        fields.name("name"),
        fields.required("part"),
        every,
        fields.choice("spacing", 0) == 1,
        fields.integer("start", 0, 0, SPACING),
        at,
        least,
        fields.integer("within", 4, 0, SPACING),
        fields.integer("long", 2, 1, 64),
        fields.integer("wide", 2, 1, 33),
        TypeSpec.Aside.values()[fields.choice("side", 0)],
        fields.integer("across", 0, -ACROSS, ACROSS),
        to,
        rise,
        shareRise,
        hasRise,
        cap,
        capDeep,
        capOut,
        footing,
        fields.integer("footing_out", 1, 1, 16),
        fields.integer("footing_deep", 1, 1, 64),
        bearing,
        down,
        heads);
  }

  /// Refuses what says where a support stands and does not go together.
  private static void requirePlaces(TypeFields fields, long every, @Nullable Ratio at) {
    if ((every == 0) == (at == null)) {
      throw fields.stop("at", "a support has exactly one of every and at");
    }
    fields.only("least", every > 0, "every");
    fields.only("within", at != null, "at");
    requireFixedStart(fields, every);
  }

  /// Refuses `spacing` and `start` where there is no spacing for them to lay out. A brace has its
  /// own rule, since its `start` counts places with either spacing.
  private static void requireFixedStart(TypeFields fields, long every) {
    fields.only("spacing", every > 0, "every");
    fields.only("start", every > 0, "every");
    fields.only("start", fields.choice("spacing", 0) == 1, "spacing = fixed");
  }

  private static List<TypeSpec.Guide> guides(
      TypeFields type, StructureType.Kind kind, List<TypeSpec.Support> supports) {
    var guides = new ArrayList<TypeSpec.Guide>();
    int count = type.count("guides");
    Map<Name, List<TypeSpec.Point>> points = points(type, count);
    for (int i = 0; i < count; i++) {
      TypeFields fields = type.record("guides", i);
      List<TypeSpec.Point> own = points.getOrDefault(fields.required("name"), List.of());
      TypeSpec.Guide guide = guide(fields, kind == StructureType.Kind.BRIDGE, own);
      long repeating = supports.stream().filter(support -> support.every() > 0).count();
      if (guide.overSpan() && repeating != 1) {
        throw fields.stop(
            "over", "over = span needs exactly one support that has every, not " + repeating);
      }
      guides.add(guide);
    }
    return guides;
  }

  /// The points of each guide that has any, in the order they are written.
  private static Map<Name, List<TypeSpec.Point>> points(TypeFields type, int guides) {
    Set<Name> names = new HashSet<>();
    for (int i = 0; i < guides; i++) {
      names.add(type.record("guides", i).required("name"));
    }

    var points = new HashMap<Name, List<TypeSpec.Point>>();
    int count = type.count("points", ALL_POINTS);
    for (int i = 0; i < count; i++) {
      TypeFields fields = type.record("points", i);
      Name guide = fields.required("guide");
      if (!names.contains(guide)) {
        throw fields.stop("guide", "guide is " + guide.text() + ", which is not a guide");
      }
      List<TypeSpec.Point> own = points.computeIfAbsent(guide, _ -> new ArrayList<>());
      if (own.size() == POINTS) {
        throw fields.stop("guide", "guide " + guide.text() + " has more than 64 points");
      }
      var point =
          new TypeSpec.Point(
              fields.requiredNumber("at", 0, 1),
              fields.integer("up", 0, -UP, UP),
              fields.number("share", -4, 4, Ratio.ZERO),
              fields.integer("across", 0, -ACROSS, ACROSS));
      if (!own.isEmpty() && point.at().compareTo(own.getLast().at()) <= 0) {
        throw fields.stop(
            "at", "at is not above that of the point before it of guide " + guide.text());
      }
      own.add(point);
    }
    return points;
  }

  /// Refuses what a guide has points or a `join` beside that does not go with them.
  private static void requirePoints(TypeFields fields, List<TypeSpec.Point> points) {
    fields.only("join", !points.isEmpty(), "points");
    if (points.isEmpty()) {
      return;
    }
    if (points.size() == 1) {
      throw fields.stop("name", "it has 1 point, and a guide with points has 2 to 64");
    }
    for (String field : List.of("up_middle", "up_end", "share_middle", "share_end")) {
      if (fields.has(field)) {
        throw fields.stop(field, field + " is written, and a guide with points has none");
      }
    }
  }

  private static TypeSpec.Guide guide(
      TypeFields fields, boolean bridge, List<TypeSpec.Point> points) {
    Ratio from = fields.number("from", 0, 1, Ratio.ZERO);
    Ratio to = fields.number("to", 0, 1, Ratio.ONE);
    if (from.compareTo(to) >= 0) {
      throw fields.stop(fields.has("to") ? "to" : "from", "from has to be less than to");
    }
    long up = fields.integer("up", 0, -UP, UP);
    Ratio share = fields.number("share", -4, 4, Ratio.ZERO);
    Optional<Name> part = fields.name("part");
    requirePoints(fields, points);

    return new TypeSpec.Guide(
        fields.required("name"),
        TypeSpec.Aside.values()[fields.choice("side", 0)],
        fields.integer("across", 0, -ACROSS, ACROSS),
        TypeSpec.Base.values()[fields.choice("base", 0)],
        bridge && fields.choice("over", 0) == 1,
        from,
        to,
        up,
        fields.integer("up_middle", -UP, UP),
        fields.integer("up_end", up, -UP, UP),
        share,
        fields.number("share_middle", -4, 4),
        fields.number("share_end", -4, 4, share),
        part,
        fields.integer("wide", 1, 1, 33),
        fields.integer("deep", 1, 1, 64),
        points,
        TypeSpec.Join.values()[fields.choice("join", 0)]);
  }

  private static List<TypeSpec.Drawn> sections(TypeFields type, boolean bridge) {
    var sections = new ArrayList<TypeSpec.Drawn>();
    int count = type.count("sections");
    for (int i = 0; i < count; i++) {
      TypeFields fields = type.record("sections", i);
      long every = fields.integer("every", 0, 1, SPACING);
      requireFixedStart(fields, every);
      fields.only("long", every > 0, "every");
      Optional<Name> section = fields.name("section");
      Optional<Name> part = fields.name("part");
      if (section.isPresent() == part.isPresent()) {
        throw fields.stop("part", "a record of sections has exactly one of section and part");
      }
      sections.add(
          new TypeSpec.Drawn(
              section,
              part,
              fields.required("follows"),
              fields.integer("across", 0, -ACROSS, ACROSS),
              fields.integer("up", 0, -UP, UP),
              every,
              fields.choice("spacing", 0) == 1,
              fields.integer("start", 0, 0, SPACING),
              fields.integer("long", 1, 1, 64),
              bridge && fields.choice("into_deck", 0) == 1));
    }
    return sections;
  }

  private static List<TypeSpec.Bracing> braces(TypeFields type, StructureType.Kind kind) {
    var braces = new ArrayList<TypeSpec.Bracing>();
    int count = type.count("braces");
    for (int i = 0; i < count; i++) {
      braces.add(brace(type.record("braces", i), kind == StructureType.Kind.BRIDGE));
    }
    return braces;
  }

  private static TypeSpec.Bracing brace(TypeFields fields, boolean bridge) {
    long every = fields.integer("every", 0, 1, SPACING);
    @Nullable Ratio at = fields.number("at", 0, 1);
    if (every > 0 && at != null) {
      throw fields.stop("at", "a brace has at most one of every and at");
    }
    fields.only("spacing", every > 0, "every");
    fields.only("start", every > 0, "every");
    fields.only("step", every > 0, "every");
    fields.only("reach", every == 0, "at, or a support at one end without every");

    return new TypeSpec.Bracing(
        fields.required("brace"),
        fields.name("joint"),
        fields.required("from"),
        fields.required("to"),
        fields.integer("from_across", 0, -ACROSS, ACROSS),
        fields.integer("to_across", 0, -ACROSS, ACROSS),
        fields.integer("from_up", 0, -UP, UP),
        fields.integer("to_up", 0, -UP, UP),
        fields.choice("to_side", 0) == 1,
        every,
        fields.choice("spacing", 0) == 1,
        fields.integer("start", 0, 0, SPACING),
        fields.number("step", -ACROSS, ACROSS, Ratio.ZERO),
        at,
        fields.number("reach", -1, 1, Ratio.ZERO),
        TypeSpec.Where.values()[fields.choice("where", 0)],
        bridge ? fields.integer("clear_over_deck", 0, UP) : OptionalLong.empty());
  }

  private static List<TypeSpec.Row> slots(TypeFields type) {
    var slots = new ArrayList<TypeSpec.Row>();
    int count = type.count("slots");
    for (int i = 0; i < count; i++) {
      TypeFields fields = type.record("slots", i);
      long every = fields.integer("every", 0, 1, SPACING);
      requireFixedStart(fields, every);
      slots.add(
          new TypeSpec.Row(
              fields.required("name"),
              fields.required("follows"),
              fields.integer("across", 0, -ACROSS, ACROSS),
              fields.integer("up", 0, -UP, UP),
              Math.max(every, 1),
              fields.has("spacing"),
              fields.choice("spacing", 0) == 1,
              fields.integer("start", 0, 0, SPACING)));
    }
    return slots;
  }

  // Walls and tunnels

  private static TypeSpec.Wall wall(TypeFields type) {
    Optional<Name> coping = type.name("coping");
    type.only("coping_out", coping.isPresent(), "coping");
    Optional<Name> footing = type.name("footing");
    type.only("footing_out", footing.isPresent(), "footing");
    type.only("footing_deep", footing.isPresent(), "footing");
    boolean topLine = type.choice("top", 0) == 1;
    type.only("top_up", !topLine, "top = crest");

    return new TypeSpec.Wall(
        type.required("part"),
        type.integer("thick", 2, 1, 33),
        type.number("batter", 0, 1, Ratio.ZERO),
        type.number("batter_back", 0, 1, Ratio.ZERO),
        courses(type),
        coping,
        type.integer("coping_out", 0, 0, 8),
        footing,
        type.integer("footing_out", 1, 1, 16),
        type.integer("footing_deep", 1, 1, 64),
        type.integer("returns", 3, 0, 64),
        topLine,
        type.integer("top_up", 0, 0, UP),
        type.integer("top_height", 1, UP),
        type.choice("faces", 0) == 1,
        type.choice("holds", 0) == 1,
        Supports.Bearing.values()[type.choice("bearing", 0)],
        type.integer("least_courses", 3, 1, UP));
  }

  private static List<TypeSpec.Course> courses(TypeFields type) {
    var courses = new ArrayList<TypeSpec.Course>();
    int count = type.count("courses");
    for (int i = 0; i < count; i++) {
      TypeFields fields = type.record("courses", i);
      long deep = fields.integer("deep", 1, 1, 64);
      long every = fields.integer("every", 0, 1, UP);
      if (every > 0 && every <= deep) {
        throw fields.stop("every", "every is " + every + ", which is not more than deep, " + deep);
      }
      courses.add(
          new TypeSpec.Course(
              fields.required("part"),
              deep,
              fields.choice("from", 0) == 1,
              fields.integer("offset", 0, 0, UP),
              every));
    }
    return courses;
  }

  private static TypeSpec.Tunnel tunnel(TypeFields type) {
    var layers = new ArrayList<TypeSpec.Layer>();
    int count = type.requiredCount("lining");
    if (count == 0) {
      throw type.stop("lining", "lining has no record, and a tunnel needs one at least");
    }
    for (int i = 0; i < count; i++) {
      TypeFields fields = type.record("lining", i);
      TypeSpec.Sides where = TypeSpec.Sides.values()[fields.choice("where", 0)];
      layers.add(new TypeSpec.Layer(fields.required("part"), where));
    }

    Optional<Name> rib = type.name("rib");
    type.only("rib_every", rib.isPresent(), "rib");
    type.only("rib_long", rib.isPresent(), "rib");
    long ribEvery = type.integer("rib_every", 6, 2, SPACING);
    long ribLong = type.integer("rib_long", 1, 1, 64);
    if (ribLong >= ribEvery) {
      throw type.stop(
          "rib_long", "rib_long is " + ribLong + ", which is not less than rib_every, " + ribEvery);
    }
    Optional<Name> portalSection = type.name("portal_section");
    type.only("portal_long", portalSection.isPresent(), "portal_section");
    if (portalSection.isPresent()) {
      requireNoPortalForm(type);
    }

    int form = type.choice("portal_form", 0);
    TypeSpec.Portal portal = TypeSpec.Portal.values()[form];
    boolean built = portal != TypeSpec.Portal.FLUSH;
    type.only("portal", built, "a headwall or a collar");
    type.only("portal_up", built, "a headwall or a collar");
    type.only("portal_out", built, "a headwall or a collar");

    String method = List.of("bored", "covered", "either").get(type.choice("method", 0));
    return new TypeSpec.Tunnel(
        method,
        type.integer("clear_width", 1, 65),
        type.integer("clear_height", 7, 2, 64),
        type.integer("min_cover", 2, 2, UP),
        layers,
        rib,
        ribEvery,
        ribLong,
        type.name("portal"),
        portal,
        type.integer("portal_up", 2, 0, 64),
        type.integer("portal_out", 3, 0, 64),
        portalSection,
        type.integer("portal_long", 1, 1, 64),
        type.integer("max_void", 32, 0, 4096));
  }

  /// A drawn portal is the whole of a portal, so nothing that shapes one of the forms goes with it.
  private static void requireNoPortalForm(TypeFields type) {
    for (String field : List.of("portal", "portal_form", "portal_up", "portal_out")) {
      if (type.has(field)) {
        throw type.stop(field, field + " is written, and portal_section draws the portal instead");
      }
    }
  }

  // Rules between records

  private static void requireBraceEnds(TypeFields type, TypeSpec spec) {
    for (int i = 0; i < spec.braces().size(); i++) {
      TypeSpec.Bracing brace = spec.braces().get(i);
      TypeFields fields = type.record("braces", i);
      boolean fromSupport = spec.support(brace.from()).isPresent();
      boolean toSupport = spec.support(brace.to()).isPresent();
      boolean placed = brace.every() > 0 || brace.at() != null;
      if (!placed && !fromSupport && !toSupport) {
        throw fields.stop("every", "it has no every or at, and no support at either end");
      }
      if (fromSupport && toSupport && brace.from().equals(brace.to())) {
        requireAcross(fields, brace, placed);
      } else if (fromSupport && toSupport && !placed) {
        throw fields.stop("every", "a brace between two supports has an at or an every");
      }
      boolean bothSides =
          spec.sideOf(brace.from()) == TypeSpec.Aside.BOTH
              && spec.sideOf(brace.to()) == TypeSpec.Aside.BOTH;
      if (brace.opposite() && !bothSides) {
        throw fields.stop("to_side", "to_side = opposite needs side = both at both ends");
      }
    }
  }

  /// Refuses a support at a fixed place that holds up a guide which changes across and repeats in
  /// each span. Where the guide is at the support is not known until every support stands.
  private static void requireHeldGuides(TypeFields type, TypeSpec spec) {
    for (int i = 0; i < spec.supports().size(); i++) {
      TypeSpec.Support support = spec.supports().get(i);
      Optional<TypeSpec.Guide> held =
          support.to().flatMap(spec::guide).filter(guide -> guide.overSpan() && guide.swings());
      if (support.at() != null && held.isPresent()) {
        throw type.record("supports", i)
            .stop(
                "to",
                "it holds up "
                    + held.get().name().text()
                    + ", which runs over the spans and changes across, and a support with at"
                    + " cannot follow that");
      }
    }
  }

  private static void requireAcross(TypeFields fields, TypeSpec.Bracing brace, boolean placed) {
    if (!brace.opposite()) {
      throw fields.stop("to_side", "a brace whose ends are one support has to_side = opposite");
    }
    if (placed || brace.reach().compareTo(Ratio.ZERO) != 0) {
      throw fields.stop("to", "a brace whose ends are one support has no every, at or reach");
    }
  }

  /// A guide with `side = both` names its columns with `_left` and `_right`, and a slot on one
  /// becomes two slots named that way. No two may come out alike.
  private static void requireDistinctNames(Box site, TypeSpec spec) {
    Set<String> sections = new HashSet<>();
    for (int i = 0; i < spec.guides().size(); i++) {
      TypeSpec.Guide guide = spec.guides().get(i);
      requireNew(site, spec, sections, guide.name().text(), guide.side(), "guides", i);
    }
    for (int i = 0; i < spec.supports().size(); i++) {
      TypeSpec.Support support = spec.supports().get(i);
      if (support.name().isPresent()) {
        String name = support.name().get().text();
        requireNew(site, spec, sections, name, support.side(), "supports", i);
      }
    }
    Set<String> slots = new HashSet<>();
    for (int i = 0; i < spec.slots().size(); i++) {
      TypeSpec.Row row = spec.slots().get(i);
      TypeSpec.Aside side = spec.sideOf(row.follows());
      requireNew(site, spec, slots, row.name().text(), side, "slots", i);
    }
  }

  private static void requireNew(
      Box site,
      TypeSpec spec,
      Set<String> taken,
      String name,
      TypeSpec.Aside side,
      String member,
      int row) {
    List<String> names =
        side == TypeSpec.Aside.BOTH ? List.of(name + "_left", name + "_right") : List.of(name);
    for (String full : names) {
      if (!taken.add(full)) {
        String reason =
            "The type "
                + spec.name().text()
                + " cannot be laid out: record "
                + (row + 1)
                + " of "
                + member
                + ": two have the name "
                + full
                + " once _left and _right are added.";
        throw new Refusal(reason, site)
            .at(new StopSubject(spec.name(), new Name(member), row, new Name("name")));
      }
    }
  }
}
