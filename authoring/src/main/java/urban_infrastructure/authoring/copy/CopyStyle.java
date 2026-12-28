package urban_infrastructure.authoring.copy;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.assemblyengine.authoring.api.AuthoringRegistry;
import org.assemblyengine.authoring.api.DataFile;
import org.assemblyengine.authoring.api.DesignEdit;
import org.assemblyengine.authoring.api.Edit;
import org.assemblyengine.authoring.api.Job;
import org.assemblyengine.authoring.api.Stop;
import org.assemblyengine.authoring.api.Stopped;
import org.assemblyengine.authoring.api.SurveyDeclaration;
import org.assemblyengine.authoring.api.SurveyOutcome;
import org.assemblyengine.authoring.api.SurveyProblem;
import org.assemblyengine.authoring.api.SurveyProposal;
import org.assemblyengine.extension.api.Member;
import org.assemblyengine.extension.api.Name;
import org.assemblyengine.extension.api.space.BlockState;
import org.assemblyengine.extension.api.space.Box;
import org.assemblyengine.extension.api.space.Position;

/// Copy style: surveys something built and proposes a kit and a structure type that draw it again
/// along another line. It reads the boxes and writes nothing itself.
public final class CopyStyle {
  private static final Name NAME = new Name("name");
  private static final Name KIND = new Name("kind");

  private static final Member NAMED = Member.openName(NAME, new Name("style"));

  private static final Member KINDS =
      Member.optional(Member.choice(KIND, "bridge", "wall", "tunnel"));

  private CopyStyle() {}

  /// Registers the survey `copy_style`.
  ///
  /// @param registry the registry of the authoring part
  public static void register(AuthoringRegistry registry) {
    registry.survey(
        new SurveyDeclaration(new Name("copy_style"), List.of(NAMED, KINDS), CopyStyle::survey));
  }

  private static SurveyOutcome survey(SurveyProblem problem, Job job) {
    String name = problem.settings().name(NAME).text();
    if (problem.hasElement(new Name(name)) || problem.hasDataFile("kits/" + name + ".aekit")) {
      return stopped(
          "The name " + name + " is taken by an element or a kit of this site. Give another name.",
          problem);
    }
    try {
      return proposal(problem, job, name);
    } catch (Unreadable unreadable) {
      return new Stopped(
          unreadable.getMessage(), List.of(new Stop(unreadable.getMessage(), unreadable.box())));
    }
  }

  /// A clear height of the site, as a solve reads it.
  private static long clearance(SurveyProblem problem, String setting) {
    return problem.setting(new Name("urban_infrastructure"), new Name(setting)).integerOrDefault();
  }

  private static SurveyOutcome stopped(String reason, SurveyProblem problem) {
    return new Stopped(reason, List.of(new Stop(reason, problem.boxes().getFirst())));
  }

  private static SurveyOutcome proposal(SurveyProblem problem, Job job, String name) {
    BoxReader.Read read = BoxReader.read(problem, job);
    if (read.scene().built().isEmpty()) {
      return stopped(
          "Nothing built stands in the box: it holds only air, water, ground and what grows. Look for a bridge, wall or tunnel.",
          problem);
    }
    Runnable watch = watch(job, problem.boxes().getFirst());
    var selected = Kinds.of(read, kind(problem), watch);
    read = selected.read();
    Scene scene = read.scene();
    var kind = selected.kind();
    if (kind == KindFinder.Kind.WALL) {
      return WallProposal.of(problem, read, name, watch, selected.other());
    }
    if (kind == KindFinder.Kind.TUNNEL) {
      String word = "tunnel";
      return stopped(
          "The box holds what looks like a "
              + word
              + ". Copy style copies bridges and walls so far. If you meant a bridge, draw the box around"
              + " it alone, with its deck and its supports."
              + read.depthHint(),
          problem);
    }
    boolean enclosed;
    Shape shape;
    BridgeProposal.Text text;
    try {
      shape = Shape.of(scene, watch);
      enclosed =
          !problem.settings().has(KIND)
              && BridgeEvidence.enclosed(shape, scene, problem.boxes().getFirst());
      text = BridgeProposal.write(shape, name, scene.usual());
    } catch (Unreadable unreadable) {
      if (!problem.settings().has(KIND) && unreadable.getMessage().contains("lies on the ground")) {
        return WallProposal.of(problem, read, name, watch, selected.other());
      }
      // What was left out of the reading may be why.
      throw new Unreadable(unreadable.getMessage() + read.hints(), unreadable.box());
    }
    Optional<SurveyOutcome> unheld = unheld(problem, text.blocks(), scene, read.depthHint());
    if (unheld.isPresent()) {
      return unheld.get();
    }
    watch.run();
    BridgeComparison compared;
    try {
      compared = BridgeComparison.of(shape, name, text, read);
    } catch (Unreadable unreadable) {
      if (!text.goesOn()) {
        throw BridgeEvidence.explain(unreadable, problem.settings().has(KIND));
      }
      // What a fixed spacing stands past the last support found may be held up by nothing.
      text = BridgeProposal.write(shape, name, scene.usual(), false);
      compared = BridgeComparison.of(shape, name, text, read);
    }
    if (enclosed) {
      BridgeEvidence.requireFit(compared, problem.boxes().getFirst(), read.hints());
    }
    var notes = new ArrayList<>(read.notes());
    if (!selected.other().isEmpty()) {
      notes.add(selected.other());
    }
    notes.addAll(text.notes());
    notes.addAll(
        Siting.of(
            shape.aside(),
            compared,
            read,
            clearance(problem, "clear_over_water"),
            clearance(problem, "clear_over_road")));
    Summary.Written summary = Summary.of(shape, name, text, notes, compared, read);

    return offered(name, "bridge_type", text.type(), text.kit(), summary);
  }

  /// Use the same proposal format for each kind.
  static SurveyProposal offered(
      String name, String kind, Map<String, String> fields, String kit, Summary.Written summary) {
    var members = new ArrayList<Edit>();
    fields.forEach((member, value) -> members.add(new Edit(new Name(member), value)));
    var file =
        new DataFile(
            "kits/" + name + ".aekit", ByteBuffer.wrap(kit.getBytes(StandardCharsets.UTF_8)));
    var type =
        new DesignEdit.NewElement("urban_infrastructure", new Name(kind), new Name(name), members);
    return new SurveyProposal(List.of(file), List.of(type), summary.text(), summary.stops());
  }

  /// A stop with a place for each block that the kit would write and that no kit of this site can
  /// hold, or empty when it can hold them all. The Engine refuses a proposed kit that has one.
  ///
  /// @param blocks each block with the states the kit writes of it, which is what it is judged by
  static Optional<SurveyOutcome> unheld(
      SurveyProblem problem, List<BlockState> blocks, Scene scene, String depthHint) {
    var names = new TreeSet<String>();
    blocks.stream()
        .filter(block -> !problem.kitTakes(block))
        .forEach(block -> names.add(block.block()));
    var stops = new ArrayList<Stop>();
    for (String name : names) {
      Position first =
          scene.built().entrySet().stream()
              .filter(built -> built.getValue().block().equals(name))
              .map(Map.Entry::getKey)
              .findFirst()
              .orElseThrow();
      stops.add(
          new Stop(
              "A kit of this site cannot hold the block "
                  + name
                  + " at "
                  + BoxReader.written(first)
                  + ". A block that joins its neighbors needs a block pack that says how."
                  + depthHint,
              new Box(first, first)));
    }
    return stops.isEmpty()
        ? Optional.empty()
        : Optional.of(
            new Stopped(stops.stream().map(Stop::reason).collect(Collectors.joining(" ")), stops));
  }

  /// Ends the survey once its job is cancelled.
  static Runnable watch(Job job, Box box) {
    return () -> {
      if (job.cancelled()) {
        throw new Unreadable("The survey was cancelled.", box);
      }
    };
  }

  private static KindFinder.Kind kind(SurveyProblem problem) {
    if (problem.settings().has(KIND)) {
      return KindFinder.Kind.values()[problem.settings().choice(KIND)];
    }
    return null;
  }
}
