package urban_infrastructure.authoring;

import java.util.Map;
import java.util.TreeMap;

/// How a picture shows each block of the shipped kits: the flat color of its material and its
/// shape. The colors lean on the game's and are pushed apart where its own grays look alike, so
/// that the roles can be told apart.
final class BlockLooks {
  /// What a block is made of, with the color of its front face.
  enum Material {
    STONE_BRICKS(0x7d7d7d),
    POLISHED_ANDESITE(0x93a096),
    COBBLESTONE(0x5c5650),
    SMOOTH_STONE(0xbdbdbd),
    DARK_OAK(0x4a3018),
    SPRUCE(0x7a5a34),
    STRIPPED_SPRUCE(0xa8854f),
    IRON_BARS(0x9fb4c4),
    CHAIN(0x46506a),
    GLOWSTONE(0xe8b85a),
    LANTERN(0xf08a24),
    LIGHT_GRAY_CONCRETE(0x96978f),
    WHITE_CONCRETE(0xe4e7e8),
    GRAY_CONCRETE(0x4b5054),
    GRAY_GLASS(0x5f7f90),
    IRON_BLOCK(0xc9d3e0),
    SEA_LANTERN(0xa9e0d4),
    ANDESITE(0x808594),
    SMOOTH_QUARTZ(0xefe6d8),
    BIRCH(0xc9b77f),
    LADDER(0x9a7640);

    private final int color;

    Material(int color) {
      this.color = color;
    }

    int color() {
      return color;
    }
  }

  /// The shapes a picture draws.
  enum Shape {
    CUBE,
    SLAB,
    STAIRS,
    WALL,
    PANE,
    BARS,
    FENCE,
    CHAIN,
    LANTERN,
    TRAPDOOR,
    LADDER
  }

  /// The material and shape of one block.
  record Look(Material material, Shape shape) {}

  private static final Map<String, Look> LOOKS = looks();

  private BlockLooks() {}

  /// The look of a block by its id without the `minecraft:` namespace. A block that a kit newly
  /// uses has to be given one here.
  static Look of(String block) {
    Look look = LOOKS.get(block);
    if (look == null) {
      throw new AssertionError("the pictures have no color and shape for " + block);
    }
    return look;
  }

  private static Map<String, Look> looks() {
    var looks = new TreeMap<String, Look>();
    put(looks, Material.SPRUCE, Shape.TRAPDOOR, "spruce_trapdoor");
    put(looks, Material.BIRCH, Shape.TRAPDOOR, "birch_trapdoor");
    put(looks, Material.LADDER, Shape.LADDER, "ladder");
    put(looks, Material.STONE_BRICKS, Shape.CUBE, "stone_bricks");
    put(looks, Material.STONE_BRICKS, Shape.SLAB, "stone_brick_slab");
    put(looks, Material.STONE_BRICKS, Shape.STAIRS, "stone_brick_stairs");
    put(looks, Material.STONE_BRICKS, Shape.WALL, "stone_brick_wall");
    put(looks, Material.POLISHED_ANDESITE, Shape.CUBE, "polished_andesite");
    put(looks, Material.POLISHED_ANDESITE, Shape.SLAB, "polished_andesite_slab");
    put(looks, Material.POLISHED_ANDESITE, Shape.STAIRS, "polished_andesite_stairs");
    put(looks, Material.COBBLESTONE, Shape.CUBE, "cobblestone");
    put(looks, Material.SMOOTH_STONE, Shape.CUBE, "smooth_stone");
    put(looks, Material.SMOOTH_STONE, Shape.SLAB, "smooth_stone_slab");
    put(looks, Material.DARK_OAK, Shape.CUBE, "dark_oak_planks");
    put(looks, Material.DARK_OAK, Shape.FENCE, "dark_oak_fence");
    put(looks, Material.SPRUCE, Shape.CUBE, "spruce_planks");
    put(looks, Material.SPRUCE, Shape.SLAB, "spruce_slab");
    put(looks, Material.SPRUCE, Shape.STAIRS, "spruce_stairs");
    put(looks, Material.STRIPPED_SPRUCE, Shape.CUBE, "stripped_spruce_log");
    put(looks, Material.IRON_BARS, Shape.BARS, "iron_bars");
    put(looks, Material.CHAIN, Shape.CHAIN, "chain");
    put(looks, Material.GLOWSTONE, Shape.CUBE, "glowstone");
    put(looks, Material.LANTERN, Shape.LANTERN, "lantern");
    put(looks, Material.LIGHT_GRAY_CONCRETE, Shape.CUBE, "light_gray_concrete");
    put(looks, Material.WHITE_CONCRETE, Shape.CUBE, "white_concrete");
    put(looks, Material.GRAY_CONCRETE, Shape.CUBE, "gray_concrete");
    put(looks, Material.GRAY_GLASS, Shape.PANE, "gray_stained_glass_pane");
    put(looks, Material.IRON_BLOCK, Shape.CUBE, "iron_block");
    put(looks, Material.SEA_LANTERN, Shape.CUBE, "sea_lantern");
    put(looks, Material.ANDESITE, Shape.SLAB, "andesite_slab");
    put(looks, Material.ANDESITE, Shape.STAIRS, "andesite_stairs");
    put(looks, Material.SMOOTH_QUARTZ, Shape.SLAB, "smooth_quartz_slab");
    put(looks, Material.SMOOTH_QUARTZ, Shape.STAIRS, "smooth_quartz_stairs");
    return looks;
  }

  private static void put(Map<String, Look> looks, Material material, Shape shape, String block) {
    looks.put("minecraft:" + block, new Look(material, shape));
  }
}
