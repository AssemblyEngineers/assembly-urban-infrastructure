# Release notes

## Bridges over supports

Solving a bridge again now closes the half-block gaps under top slabs of its own deck where a
support, cap or abutment stands directly below. The plan replaces each such slab with a dry
double slab of the same block where available. This includes the curbs over the crossheads of
`std_bents` in both shipped kits.

The Engine joins iron bars to the solid face of a double slab beside them. This can change the
connections of the stays at the ends of `std_suspension`. No block is added, removed or moved.
