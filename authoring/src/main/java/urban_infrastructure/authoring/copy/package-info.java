/// Copy style: the survey that reads a built structure and proposes a kit and a structure type from
/// it. [urban_infrastructure.authoring.copy.CopyStyle] is the survey. The rest reads a scene of
/// built blocks and writes nothing to the world.
///
/// One class finds what kind of structure a box holds, and one per kind reads its shape. Only
/// bridges are read so far.
package urban_infrastructure.authoring.copy;
