package urban_infrastructure.authoring;

import java.util.Set;
import java.util.TreeSet;
import org.assemblyengine.extension.api.Name;

/// Every name that a type asks its kit for. They are all asked before anything is built, so that a
/// kit that lacks one stops the solve also where the line would build nothing of it, such as the
/// footing of a support that is left out. Nothing stands in for a name that is missing.
///
/// No type writes the name of a part of the kit.
final class KitNames {
  private final Frame frame;
  private final TypeSpec spec;

  /// The roles asked for so far. Names are compared by their text.
  private final Set<String> roles = new TreeSet<>();

  private KitNames(Frame frame) {
    this.frame = frame;
    this.spec = frame.spec;
  }

  /// Stops on the first name the kit lacks, in the order the layout would build them.
  static void require(Frame frame) {
    var names = new KitNames(frame);
    switch (frame.spec.kind()) {
      case BRIDGE -> names.bridge();
      case WALL -> names.wall();
      case TUNNEL -> names.tunnel();
    }
    names.braces();
  }

  private void bridge() {
    guides();
    sections();
    supports();
    spec.abutment().ifPresent(abutment -> role(abutment, "abutment", -1, "abutment"));
    spec.underside().ifPresent(underside -> role(underside, "underside", -1, "underside"));
    // A carried deck's edge is the road's own, so only a deck of the bridge's own has step roles.
    if (frame.request.deck() instanceof TypeDeck.Own) {
      StepBlocks.require(frame, roles);
    }
  }

  private void wall() {
    TypeSpec.Wall wall = spec.requiredWall();
    role(wall.part(), "part", -1, "part");
    wall.footing().ifPresent(name -> role(name, "footing", -1, "footing"));
    for (int i = 0; i < wall.courses().size(); i++) {
      role(wall.courses().get(i).part(), "courses", i, "part");
    }
    wall.coping().ifPresent(name -> role(name, "coping", -1, "coping"));
    guides();
    sections();
    supports();
  }

  /// A tunnel that draws its lining from a section of the kit does not use the layers of its type.
  /// A drawn portal asks for no role, and a `flush` portal builds nothing.
  private void tunnel() {
    TypeSpec.Tunnel tunnel = spec.requiredTunnel();
    guides();
    frame
        .request
        .choices()
        .lining()
        .ifPresentOrElse(
            section -> frame.requireSection(section, "lining", -1, "lining"), this::layers);
    tunnel.rib().ifPresent(name -> role(name, "rib", -1, "rib"));
    if (tunnel.portalSection().isPresent()) {
      frame.requireSection(tunnel.portalSection().get(), "portal_section", -1, "portal_section");
    } else if (tunnel.portalForm() != TypeSpec.Portal.FLUSH) {
      role(tunnel.portal().orElse(tunnel.lining().getFirst().part()), "portal", -1, "portal");
    }
    sections();
  }

  private void layers() {
    for (int i = 0; i < spec.requiredTunnel().lining().size(); i++) {
      role(spec.requiredTunnel().lining().get(i).part(), "lining", i, "part");
    }
  }

  private void guides() {
    for (int i = 0; i < spec.guides().size(); i++) {
      int row = i;
      spec.guides().get(i).part().ifPresent(name -> role(name, "guides", row, "part"));
    }
  }

  private void sections() {
    for (int i = 0; i < spec.sections().size(); i++) {
      TypeSpec.Drawn record = spec.sections().get(i);
      int row = i;
      record.section().ifPresent(name -> frame.requireSection(name, "sections", row, "section"));
      record.part().ifPresent(name -> role(name, "sections", row, "part"));
    }
  }

  private void supports() {
    for (int i = 0; i < spec.supports().size(); i++) {
      TypeSpec.Support support = spec.supports().get(i);
      int row = i;
      role(support.part(), "supports", i, "part");
      support.footing().ifPresent(name -> role(name, "supports", row, "footing"));
      support.cap().ifPresent(name -> role(name, "supports", row, "cap"));
      support.heads().forEach(this::head);
    }
  }

  private void head(TypeSpec.Head head) {
    role(head.part(), "heads", head.row(), "part");
    head.edge().ifPresent(name -> role(name, "heads", head.row(), "edge"));
    head.corner().ifPresent(name -> role(name, "heads", head.row(), "corner"));
  }

  private void braces() {
    for (int i = 0; i < spec.braces().size(); i++) {
      int row = i;
      frame.requireBrace(spec.braces().get(i).brace(), "braces", i, "brace");
      spec.braces()
          .get(i)
          .joint()
          .ifPresent(joint -> frame.requireBrace(joint, "braces", row, "joint"));
    }
  }

  private void role(Name name, String member, int row, String field) {
    frame.role(name, member, row, field);
    roles.add(name.text());
  }
}
