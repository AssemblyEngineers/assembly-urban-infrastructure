package urban_infrastructure.studio;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.assemblyengine.studio.api.Contributions;
import org.assemblyengine.studio.api.ProposedEdits;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.SiteFiles;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Workspace;

/// Offers an accepted style to the bridge that was selected when it was copied, as a change that
/// the builder reviews. Nothing else is offered anything, and nothing is changed unasked. Used on
/// the event thread.
final class StyleOffer implements Registration {
  private static final String BRIDGE = "bridge";

  /// Far more than a kit that Copy style writes.
  private static final int MAX_KIT_BYTES = 8 << 20;

  /// The section that draws the deck of a width, which the width is read from.
  private static final Pattern DECK = Pattern.compile("deck_([0-9]+)");

  private final StudioContext context;
  private Registration read = () -> {};
  private Registration question = () -> {};

  StyleOffer(StudioContext context) {
    this.context = context;
  }

  /// A bridge in the design, with the file it is in and why the style's kit would not draw its
  /// deck.
  private record Bridge(String name, String file, Optional<String> misfit) {}

  /// A block's members, each with the token of its value, and where the block closes.
  record Block(Map<String, SelectedStructure.Token> members, int close) {}

  /// The change to propose, or why there is none.
  private record Reviewed(Optional<ProposedEdits.Replace> change, String refused) {}

  /// Asks whether to use a style on the one bridge among these elements, if it is still there.
  void offer(String style, List<Workspace.Element> selected) {
    read.close();
    var files = context.siteFiles();
    read =
        context
            .background()
            .submit(
                () -> bridges(files, style, selected),
                bridges -> {
                  if (bridges.size() == 1) ask(style, bridges.getFirst());
                },
                _ -> {});
  }

  private static List<Bridge> bridges(
      SiteFiles files, String style, List<Workspace.Element> selected) throws Exception {
    var bridges = new ArrayList<Bridge>();
    for (var element : selected) {
      var file = element.file();
      if (file.isEmpty()) continue;
      String text = files.readDesignText(file.get());
      if (SelectedStructure.find(text, element.id(), Set.of(BRIDGE)).structure() != null) {
        var misfit =
            read(files, path(style)).flatMap(kit -> misfit(text, element.id(), kit, style));
        bridges.add(new Bridge(element.id(), file.get(), misfit));
      }
    }
    return bridges;
  }

  private static Optional<String> read(SiteFiles files, String file) {
    try {
      return Optional.of(new String(files.readBytes(file, MAX_KIT_BYTES), StandardCharsets.UTF_8));
    } catch (Exception unread) {
      return Optional.empty();
    }
  }

  private void ask(String style, Bridge bridge) {
    var content = new InspectorColumn(context.tokens());
    content.line(
        "Sets type = "
            + style
            + " and kit = \""
            + kit(style)
            + "\" on "
            + bridge.name()
            + ". You review the change before it is kept.",
        "text-primary");
    bridge.misfit().ifPresent(words -> content.line(words, "text-primary"));
    question(style, bridge, content, Optional::empty, () -> review(style, bridge));
  }

  /// Says why no change can be made, on a question that can only be canceled.
  private void refuse(String style, Bridge bridge, String why) {
    var content = new InspectorColumn(context.tokens());
    content.line("Nothing was changed.", "text-primary");
    question(style, bridge, content, () -> Optional.of(why), () -> {});
  }

  private void question(
      String style,
      Bridge bridge,
      InspectorColumn content,
      Supplier<Optional<String>> refusal,
      Runnable confirmed) {
    question =
        context.ask(
            new Contributions.Question(
                "Use " + style + " on " + bridge.name() + "?",
                content,
                "Review change",
                refusal,
                confirmed));
  }

  /// Proposes the change to the bridge's block as its file has it now.
  private void review(String style, Bridge bridge) {
    read.close();
    var files = context.siteFiles();
    read =
        context
            .background()
            .submit(
                () -> reviewed(files, style, bridge),
                reviewed ->
                    reviewed
                        .change()
                        .ifPresentOrElse(
                            change -> propose(style, bridge, change),
                            () -> refuse(style, bridge, reviewed.refused())),
                _ -> refuse(style, bridge, gone(bridge)));
  }

  /// The kit is read too: an accept that was undone while the question was open has taken it.
  private static Reviewed reviewed(SiteFiles files, String style, Bridge bridge) throws Exception {
    if (read(files, path(style)).isEmpty()) {
      return new Reviewed(
          Optional.empty(), "The assembly no longer has the kit file " + path(style) + ".");
    }
    String text = files.readDesignText(bridge.file());
    var change =
        use(text, bridge.name(), style)
            .map(next -> new ProposedEdits.Replace(bridge.file(), text, next));
    return new Reviewed(change, gone(bridge));
  }

  private static String gone(Bridge bridge) {
    return bridge.name() + " is no longer in " + bridge.file() + ".";
  }

  private void propose(String style, Bridge bridge, ProposedEdits.Replace change) {
    context
        .proposedEdits()
        .review(
            new ProposedEdits.Proposal("Use " + style + " on " + bridge.name(), List.of(change)));
  }

  /// The kit as a design names it.
  private static String kit(String style) {
    return "kits/" + style + ".aekit";
  }

  /// The kit's file in the assembly.
  private static String path(String style) {
    return "data/" + kit(style);
  }

  /// Why the style's kit would not draw the deck of a bridge, with what the builder can do about
  /// it, or empty when nothing stands in the way. A kit that Copy style wrote draws one deck, the
  /// section `deck_` and its width. A bridge that carries something has the deck of that, which no
  /// section of its own kit draws.
  static Optional<String> misfit(String design, String bridge, String kit, String style) {
    var block = block(SelectedStructure.tokens(design), BRIDGE, bridge);
    var sections = sections(kit);
    var deck = sections.stream().map(DECK::matcher).filter(Matcher::matches).findFirst();
    if (block.isEmpty() || deck.isEmpty() || block.get().members().containsKey("carries")) {
      return Optional.empty();
    }
    String drawn = deck.get().group(1);
    var members = block.get().members();
    var width = Optional.ofNullable(members.get("width")).map(SelectedStructure.Token::text);
    var section = Optional.ofNullable(members.get("section")).map(SelectedStructure.Token::text);
    String remedy = remedy(drawn, width, section);

    if (section.isPresent()) {
      return misfitOfSection(
          bridge, style, drawn, width, section.get(), sections.contains(section.get()));
    }
    if (width.isEmpty()) {
      return Optional.of(
          bridge
              + " has no width, and "
              + style
              + " draws a deck "
              + drawn
              + " wide. "
              + remedy
              + ".");
    }
    String own = "deck_" + width.get();
    if (odd(width.get()) && sections.contains(own)) {
      return Optional.empty();
    }
    if (width.get().equals(drawn)) {
      return Optional.of(
          bridge + " is " + drawn + " wide, and a bridge takes odd widths only. " + remedy + ".");
    }
    return Optional.of(
        bridge
            + " is "
            + width.get()
            + " wide, and "
            + style
            + " draws a deck "
            + drawn
            + " wide. "
            + remedy
            + (odd(width.get()) ? orAdd(own) : "."));
  }

  /// The same for a bridge that names a section.
  ///
  /// @param drawn the width of the deck that the kit draws
  /// @param has whether the kit has the section
  private static Optional<String> misfitOfSection(
      String bridge,
      String style,
      String drawn,
      Optional<String> width,
      String section,
      boolean has) {
    String remedy = remedy(drawn, width, Optional.of(section));
    if (!has) {
      // Beside a width, only a section of that width can be added.
      boolean addable = width.isEmpty() || section.equals("deck_" + width.get());
      return Optional.of(
          bridge
              + " names section = "
              + section
              + ", which "
              + style
              + " doesn\u2019t have. "
              + remedy
              + (addable ? orAdd(section) : "."));
    }
    // A section goes with its own width or with none, and an even width can't be written.
    boolean suits = width.isEmpty() || odd(drawn) && width.get().equals(drawn);
    if (!section.equals("deck_" + drawn) || suits) {
      return Optional.empty();
    }
    return Optional.of(
        bridge
            + " is "
            + width.orElseThrow()
            + " wide, and section "
            + section
            + " draws a deck "
            + drawn
            + " wide. "
            + remedy
            + ".");
  }

  /// How a bridge takes the deck that the kit draws, as a sentence without its period. A bridge
  /// writes odd widths only, so it names the section of an even deck and leaves its width out.
  private static String remedy(String drawn, Optional<String> width, Optional<String> section) {
    if (odd(drawn)) {
      boolean leaves = section.isPresent() && !section.get().equals("deck_" + drawn);
      if (!leaves) return "Set width = " + drawn;
      return width.filter(drawn::equals).isPresent()
          ? "Take section out"
          : "Take section out and set width = " + drawn;
    }
    String even = "deck_" + drawn;
    if (section.filter(even::equals).isPresent()) return "Take width out";
    return (width.isPresent() ? "Take width out and set section = " : "Set section = ") + even;
  }

  private static String orAdd(String section) {
    return ", or add a section " + section + " to the kit.";
  }

  private static boolean odd(String width) {
    return width.matches("[0-9]*[13579]");
  }

  /// The names of a kit's sections.
  private static Set<String> sections(String kit) {
    var tokens = SelectedStructure.tokens(kit);
    var sections = new LinkedHashSet<String>();
    int depth = 0;
    for (int i = 0; i + 2 < tokens.size(); i++) {
      if (depth == 0
          && tokens.get(i).text().equals("section")
          && tokens.get(i + 2).text().equals("{")) {
        sections.add(tokens.get(i + 1).text());
      }
      depth += SelectedStructure.nesting(tokens.get(i).text());
    }
    return sections;
  }

  /// The design text with the bridge's block naming the style's type and kit: what it named is
  /// replaced, and what it left out is added at the end of the block. Empty when the text has no
  /// such block that closes.
  static Optional<String> use(String text, String bridge, String style) {
    var tokens = SelectedStructure.tokens(text);
    var found = block(tokens, BRIDGE, bridge);
    if (found.isEmpty()) return Optional.empty();
    var members = new LinkedHashMap<String, String>();
    members.put("type", style);
    members.put("kit", "\"" + kit(style) + "\"");
    var missing = new LinkedHashMap<String, String>(members);
    missing.keySet().removeAll(found.get().members().keySet());
    var next = new StringBuilder(add(text, found.get().close(), missing));

    // From the end, so that each place still holds.
    var written =
        found.get().members().entrySet().stream()
            .filter(member -> members.containsKey(member.getKey()))
            .sorted(Comparator.comparingInt(member -> -member.getValue().start()))
            .toList();
    for (var member : written) {
      next.replace(
          member.getValue().start(), member.getValue().end(), members.get(member.getKey()));
    }
    return Optional.of(next.toString());
  }

  /// The block of an element, or empty when the text has none that closes.
  static Optional<Block> block(List<SelectedStructure.Token> tokens, String kind, String name) {
    int open = open(tokens, kind, name);
    if (open < 0) return Optional.empty();
    var members = new LinkedHashMap<String, SelectedStructure.Token>();
    int depth = 1;
    for (int i = open + 1; i < tokens.size(); i++) {
      String token = tokens.get(i).text();
      depth += SelectedStructure.nesting(token);
      if (depth == 0) {
        return Optional.of(new Block(members, tokens.get(i).start()));
      }
      if (depth == 1 && i + 2 < tokens.size() && tokens.get(i + 1).text().equals("=")) {
        members.putIfAbsent(token, tokens.get(i + 2));
      }
    }
    return Optional.empty();
  }

  /// The index of the brace that opens an element's block, or -1.
  private static int open(List<SelectedStructure.Token> tokens, String kind, String name) {
    int depth = 0;
    for (int i = 0; i + 2 < tokens.size(); i++) {
      if (depth == 0
          && tokens.get(i).text().equals(kind)
          && tokens.get(i + 1).text().equals(name)
          && tokens.get(i + 2).text().equals("{")) {
        return i + 2;
      }
      depth += SelectedStructure.nesting(tokens.get(i).text());
    }
    return -1;
  }

  /// Adds members before the closing brace at `close`: a line for each where the brace has its own
  /// line, and otherwise on the line of the brace.
  private static String add(String text, int close, Map<String, String> members) {
    if (members.isEmpty()) return text;
    int start = text.lastIndexOf('\n', close) + 1;
    String indent = text.substring(start, close);
    var added = new StringBuilder();
    if (indent.isBlank()) {
      members.forEach((member, value) ->
          added
              .append(indent)
              .append("  ")
              .append(member)
              .append(" = ")
              .append(value)
              .append('\n'));
      return text.substring(0, start) + added + text.substring(start);
    }
    members.forEach(
        (member, value) -> added.append(member).append(" = ").append(value).append(' '));
    String gap = Character.isWhitespace(text.charAt(close - 1)) ? "" : " ";
    return text.substring(0, close) + gap + added + text.substring(close);
  }

  @Override
  public void close() {
    read.close();
    question.close();
  }
}
