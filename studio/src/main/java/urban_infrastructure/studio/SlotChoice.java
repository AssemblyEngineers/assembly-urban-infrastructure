package urban_infrastructure.studio;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import javax.swing.JComboBox;
import javax.swing.SwingUtilities;
import org.assemblyengine.studio.api.ProposedEdits;
import org.assemblyengine.studio.api.Registration;
import org.assemblyengine.studio.api.SiteFiles;
import org.assemblyengine.studio.api.StudioContext;
import org.assemblyengine.studio.api.Workspace;
import org.jspecify.annotations.Nullable;

/// The line of the Inspector that chooses the slot of fixtures, among those of the structure that
/// they carry. The slot that the design writes is shown also when the structure does not have it,
/// and is changed only by a change that the builder reviews. Used on the event thread.
final class SlotChoice implements Registration {
  private final StudioContext context;
  private final Runnable changed;
  private @Nullable Subject subject;

  /// What was last read of the structure of the subject, or null before the first read lands.
  private @Nullable HostSlotNames host;

  private Registration read = () -> {};
  private Registration edit = () -> {};

  /// Fixtures that write a slot.
  ///
  /// @param fixtures their name
  /// @param host the structure that they carry
  /// @param slot the slot as the design writes it
  record Subject(String fixtures, String host, String slot) {}

  /// What the list offers, with what it says of it.
  private record Item(String slot, String label) {
    @Override
    public String toString() {
      return label;
    }
  }

  /// @param changed run when there is something else to show
  SlotChoice(StudioContext context, Runnable changed) {
    this.context = context;
    this.changed = changed;
  }

  /// Shows the slot of other fixtures, or of none, and reads their structure again.
  void follow(Optional<Subject> next) {
    var now = next.orElse(null);
    // What was read of the same structure stands until the new read lands.
    if (now == null || subject == null || !now.host().equals(subject.host())) host = null;
    subject = now;
    reread();
  }

  /// Reads the structure again, which may have been solved or taken out of the design since.
  void reread() {
    read.close();
    read = () -> {};
    if (subject == null) return;
    String name = subject.host();
    var files = context.siteFiles();
    read =
        context
            .background()
            .submit(() -> HostSlotNames.read(files, name), this::landed, _ -> landed(null));
  }

  private void landed(@Nullable HostSlotNames next) {
    if (Objects.equals(host, next)) return;
    host = next;
    changed.run();
  }

  /// Adds the line, when there are fixtures with a slot and their structure has been read.
  void render(InspectorColumn column) {
    if (subject == null || host == null) return;
    String name = subject.host();
    String slot = subject.slot();
    var offered = host.offered();
    switch (host.state()) {
      case UNKNOWN -> {}
      case MISSING ->
          column.line("The assembly has no element named " + name + ".", "warning-text");
      case UNSOLVED ->
          column.line(
              "Solve " + name + " to choose a slot. These fixtures name " + slot + ".",
              "text-secondary");
      case UNREADABLE ->
          column.line(
              "Studio cannot read the solve of " + name + ". Solve it again to choose a slot.",
              "warning-text");
      case SOLVED -> {
        if (offered.isEmpty()) {
          column.line(
              "These fixtures name slot "
                  + slot
                  + ", but "
                  + name
                  + " has no slots. Draw them with a path of their own instead.",
              "warning-text");
        } else if (host.has(slot)) {
          column.line("Slot on " + name, "text-primary", list(column, offered, slot));
        } else {
          column.line(
              name + " has no slot " + slot + ". Choose one that it has.",
              "warning-text",
              list(column, offered, slot + " (not on " + name + ")"));
        }
      }
    }
  }

  /// The list of the slots, with what the design writes selected.
  ///
  /// @param written what the list says of the slot that the design writes
  private JComboBox<Item> list(InspectorColumn column, List<String> offered, String written) {
    var shown = Objects.requireNonNull(subject);
    var own = new Item(shown.slot(), written);
    var list = column.<Item>list("Slot of " + shown.fixtures());
    // A written slot that is not offered as it stands comes first, so that nothing replaces it
    // unasked.
    if (!offered.contains(shown.slot())) list.addItem(own);
    for (String slot : offered) {
      var item = slot.equals(shown.slot()) ? new Item(slot, written) : new Item(slot, slot);
      list.addItem(item);
      if (item.slot().equals(own.slot())) list.setSelectedItem(item);
    }
    if (!offered.contains(shown.slot())) list.setSelectedItem(own);
    list.addActionListener(_ -> {
      var chosen = (Item) list.getSelectedItem();
      if (chosen == null || chosen.slot().equals(shown.slot())) return;
      propose(shown, chosen.slot());
      // The design has the old slot until the change is accepted, and the list shows the design.
      SwingUtilities.invokeLater(changed);
    });
    return list;
  }

  /// Proposes that the block of the fixtures writes another slot.
  private void propose(Subject fixtures, String slot) {
    var file =
        context.selection().current().elements().stream()
            .filter(element -> element.id().equals(fixtures.fixtures()))
            .findFirst()
            .flatMap(Workspace.Element::file);
    if (file.isEmpty()) return;
    edit.close();
    var files = context.siteFiles();
    edit =
        context
            .background()
            .submit(
                () -> change(files, file.get(), fixtures.fixtures(), slot),
                change -> change.ifPresent(next -> review(fixtures.fixtures(), slot, next)),
                _ -> {});
  }

  /// The change to the file as it is now, or empty when its block no longer writes a slot.
  private static Optional<ProposedEdits.Replace> change(
      SiteFiles files, String file, String fixtures, String slot) throws Exception {
    String text = files.readDesignText(file);
    return use(text, fixtures, slot).map(next -> new ProposedEdits.Replace(file, text, next));
  }

  private void review(String fixtures, String slot, ProposedEdits.Replace change) {
    context
        .proposedEdits()
        .review(
            new ProposedEdits.Proposal("Set slot = " + slot + " on " + fixtures, List.of(change)));
  }

  /// The design text with the fixtures' block writing this slot, or empty when the text has no such
  /// block that writes one.
  static Optional<String> use(String text, String fixtures, String slot) {
    return StyleOffer.block(SelectedStructure.tokens(text), "fixtures", fixtures)
        .map(block -> block.members().get("slot"))
        .map(written ->
            new StringBuilder(text).replace(written.start(), written.end(), slot).toString());
  }

  @Override
  public void close() {
    read.close();
    edit.close();
  }
}
