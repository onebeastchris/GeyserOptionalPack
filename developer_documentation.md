<!--ts-->
   * [Introduction](#Introduction)
   * [Armor stands](#Armor-stands)
      * [Part visibility and rotation encoding](#Part-visibility-and-rotation-encoding)
      * [Geometry and attachables](#Geometry-and-attachables)
   * [Illusioners](#Illusioners)
   * [Item and block displays](#Item-and-block-displays)
   * [Killer bunnies](#Killer-bunnies)
   * [Offhand Animation](#Offhand-animation)
   * [Particles](#Particles)
      * [Sweep Attack](#Sweep-attack)
   * [Phantoms](#Phantoms)
   * [Player skin parts](#Player-skin-parts)
   * [Shulkers](#Shulkers)
   * [Skeleton horses](#Skeleton-horses)
   * [Spectral arrow entities](#Spectral-arrow-entities)
   * [Spyglass animations](#Spyglass-animations)
   * [UI modifications](#ui-modifications)
   * [Structure block texture changes (MCPE-48224)](#structure-block-texture-changes-mcpe-48224)
   * [Cherry Fence Gate Sound Fix (MCPE-168021)](#cherry-fence-gate-sound-fix-mcpe-168021)
<!--te-->

### Introduction

The GeyserIntegratedPack is compiled using a program written in Java. It contains various renderers and utilities for converting Java Edition assets into a format that works with Geyser to work on Bedrock Edition.

Entity data and entity flags (known as queries in Molang) are pieces of metadata that store various pieces of information about an entity on the Bedrock Edition of Minecraft. You can query for an entity's health, for example (a number query or an entity data), and can query for if an entity is angry (an entity flag, which is either 1.0 or 0.0 in Molang). Not all entities use every query, but every entity has access to most queries, though Bedrock by default ignores these. These queries can be sent by Geyser and change how an entity looks. We use this to our advantage in this resource pack.

### Patches
There is a system within the compiler to apply patches to the vanilla Bedrock json files. This is done by placing a `.patch.json` in the `patches` resource folder, with the same path as the file you want to patch. The patch file will be merged with the original file, replacing any existing keys. This is useful for small changes to vanilla files, such as adding an extra texture to an entity.

The source for these files is https://github.com/Mojang/bedrock-samples/tree/main/resource_pack with each patch being the same name and path as the original file but with `.json` replaced with `.patch.json`.

### Armor stands

#### Part visibility and rotation encoding

Two flags are designated for toggling an armor stand baseplate and arms. If `query.is_angry` is set to true, the render controller will not render arms on an armor stand. If `query.is_admiring` is set to true, then the armor stand will not render its baseplate. Bedrock without resource packs does not care about these values, so any setup without this resource pack will not break.

In order to easily compress and send over rotation values over the network, we cut off the float rotation values in favor of integer values. The original implementation for each rotation of a limb was set up like the following:

```c
query.example = XXXYYYZZZ
```

The first three digits were designated for the X, the second three for Y, and the final three for Z. Each one went from 0 to 360 - allowing a full rotation on each axis. Unfortunately, Bedrock has some unknown integer limit that cuts off such a large number, so a new system was designed. The final product is as follows:

```c
query.example = BXXYYZZ;
query.example_flag_one = 1.0;
query.example_flag_two = 1.0;
query.example_flag_three = 0.0;
```

B (the first digit of the number) is set up like binary - if 4 is added, then the X rotation should be added by 100; same for Y (2) and Z (1). The following numbers have the remaining value, up to 180 degrees, and are added on top of whatever B determines for that rotation. In order to compensate for the lack of range, three flags are set aside for each rotation to determine if a number is negative. If the corresponding flag of each axis is true, then the number is toggled as negative. This could also have been implemented as binary in the number, but was not implemented due to precision concerns.

#### Geometry and attachables

Bedrock entity animations and entity geometry are data driven. The geometry of the armor stand from Java to Bedrock varies. The pivot of the head is placed differently, which has been corrected for in the included armor stand geometry. Additionally, the Bedrock geometry of the armor stand is not structured to support independent animation of the chestplate area. This is due to the lack of a separate bone for the chestplate, which is also added to the armor stand geometry by this pack.

Bedrock armor is defined via attachables, which contain geometry that utilize the bone structure of the entity to which the attachable attaches. Resultantly, items placed and rendered on the armor stand via attachables do not support rotation of the chestplate either, as attachable structure depends on the geometry of the entity to which the attachable is attached. Therefore, any attachables utilizing the newly added chestplate slot must be redefined. This includes all chestplates, leggings (which place their uppermost portion on the chestplate group), and the elytra. To ensure the redefined attachable is only used in the case of armor stands, `minecraft:attachable.description.item` is set as follows:

```json
{ "minecraft:chainmail_chestplate": "query.owner_identifier == 'minecraft:armor_stand'" }
```

Above, `query.owner_identifier` returns the identifier of the entity to which the attachable is applied, and thus this attachable will only be applied when the owner identifier is `minecraft:armor_stand`.

Geyser scales down small armor stands to 0.5. However, this has the unintended side effect of making the head slot appear smaller than it does on Java Edition. Consequently, the query `q.is_baby` is applied when an armor stand is small, which is then used to trigger an animation which upscales the head slot by 1.3984. This value was derived from the [attached chart](https://cdn.discordapp.com/attachments/338267383904993291/417695114249371648/unknown.png) linked in the Blockbench Discord. Since large armor stand head slots have a scale of 0.625 to one block, downscaling by half gives a scale of 0.3125 to one block. The proper scale, per the chart, is 0.437. Thus, the slot must be upscaled by 1.3984 to compensate, which is derived by dividing 0.437 by 0.3125. Behavior pack scale is not applied to heads, pumpkins, and banners, which do render in the head slot in vanilla Bedrock. Because the downscaling is not applied to these, a Molang expression is used to set the scale to use. When a head or carved pumpkin is placed in the head slot, the scaling is done at half of 1.3984 to account for the fact that the initial downscaling was never applied. Banner scaling for small armor stands cannot be fixed at this time due to their attachment occurring above the root bone of the model, as they must use the chestplate slot on Bedrock.

```c
v.head_scale = q.is_item_name_any('slot.armor.head', 0, 'minecraft:skull', 'minecraft:carved_pumpkin') ? 0.6992 : 1.3984;
```

### Illusioners

The illusioner does not exist in Bedrock Edition. Full implementation, however, would require more than a simple texture swap. This is due to the illusioner's special attack, which creates four duplicate false illusioners, which lack a hit box. The actual illusioner remains invisible during this attack. Implementing this would likely be possible from a technical perspective, but it would require either some kind of helper entity attached to the illusioner by Geyser, such as an invisible armor stand, or the removal of invisibility during the illusioner's special attack. The former would be preferable, as it would maintain some degree of functionality for users without the pack.

Currently, the integrated pack uses a render controller to perform a simple texture swap on the illusioner. This is accomplished by replacing the evocation illager with the illusioner when the evocation illager returns true for the Molang query `q.is_bribed`. The following texture array is defined in the render controller:

```json
{
  "arrays": {
    "textures": {
      "Array.skins": [
        "Texture.default",
        "Texture.illusioner"
      ]
    }
  }
}
```

The position used in the array for the texture is then defined by `Array.skins[q.is_bribed]`.

The geometry of the evoker was also slightly modified to include the hat of the illusioner. Since Bedrock edition uses the textures of Java edition for all illagers, and the evoker has an unused hat on its Java edition texture, the render controller is also utilized to hide the the render controller is set to hide the helmet layer unless `q.is_bribed` is true. 

### Item and block displays

Geyser spawns `geysermc:item_display` and `geysermc:block_display`. They show a model from this pack, or hold the item in the main hand if there is none: flat items, custom content, blocks whose textures Bedrock lacks, and items that only the client can draw, like shields, banners with patterns and decorated pots with sherds.

`DisplayModelRenderer` makes the models from Java's block states, block models and item models, with Bedrock's own block textures. Bedrock draws a geometry with only one texture and material, so a model has one geometry for each pair of them. `display_models.json` tells Geyser which model, textures, turn, tint, animation and parts belong to a block state or item.

When a player joins, the client makes a mesh of every geometry for every controller of every entity that has it, even if no display is ever seen. So `block_display` and `item_display` only list what they can show, in their own render controllers. The same number is another model for the other entity. An item only shares a geometry with a block if all boxes are the same.

The states of a block share their geometries for the same reason. Boxes that always appear together are one bone, like `part_default_3`, and `part_visibility` in the render controllers shows it if Geyser sets its bit in `geysermc:hand`. Boxes that all states have are in the bone without a number. A block with more than 8 such parts (`MAX_PARTS`) gets another geometry, because the client works out all rules for every display in every frame. A geometry has either only the bone without a number or all of them, even if some are empty: geometries with the same bones share a skeleton, and in every frame, every display updates all skeletons that its controllers can use.

The client holds most flat items just like Java shows them, but only with the light of the world or full light. These flat items have a model instead, if the picture is the same in Bedrock: those in `HELD_DIFFERENTLY` and `LIGHT_SOURCES`, those whose picture a block has, and items that Java only shows as an icon in some display contexts, like the trident. The last ones have an entry for each of these contexts, such as `trident/6`. The others stay in the hand, because the client loads every texture of an entity when a player joins, and each one takes up to 64 KB of graphics memory.

All opaque pictures share one geometry: a front and a back, and a box for each column and row of pixels. The alpha test cuts out the shape. Pictures with half transparent pixels, like stained glass panes, have their own with a `texture_mesh`, which the client makes from the texture like for an item in a hand.

The build writes `display_models.json` next to the pack, and [GeyserMC/mappings](https://github.com/GeyserMC/mappings) has a copy for Geyser. The numbers of the models can change with every change to the models, textures or Java version. The build fails if the SHA-256 of the file isn't the one in `Constants`. Then raise both versions in `manifest.json`, build again, put the new hash into `Constants`, and copy `display_models.json` to the mappings, all together. Geyser only shows displays if the client has the version of the pack that is in this file.

In `blocks`, a block with no looks (`{}`) is one that Java doesn't draw, and a block that isn't there has to be held. `min_protocol` has the blocks and items whose textures older clients lack, with the first protocol version that has all of them. The build finds that out from the files of Bedrock's releases, see `BEDROCK_RELEASES` in `Constants`.

Each of the two entities has one render controller for the first texture of all its models, one for the second and so on. The bones with the boxes start with the name of their material, like `part_tinted`, and the controllers list a material for each of these names. Keep that list short: the client copies the choice of a material for every bone of every geometry, so a list with one entry per block shape took 2.5 GB of memory. `controller.render.default` has to stay the first one: in every frame, the client goes through the geometries of the controllers until it finds the one called `default`.

The client only draws an entity while a box around its position is on the screen, which is 32 blocks wide here. `should_update_bones_and_effects_offscreen` turns that off for displays that can reach further because of their translation or scale. The others keep it, because a display off the screen costs nearly nothing. The script runs in every frame, so it only works that out again after a change.

For a glint, Geyser sets the enchanted flag of the display. The render controllers then take the `_glint` copy of their material, with the glint as the second texture. That is a choice of two for each material, not one for each block shape. Animated textures stay on their first frame meanwhile.

Java's brightness override arrives in `geysermc:light`. A display with an override uses the `_lit` copies of the render controllers, which ignore the light of the world and take `v.brightness` instead. `pre_animation` works that out like Java's light map in the overworld, as one number: the colours of block light and of the night sky are missing.

A held item can only have the light of the world or full light, and its entity decides which. So Geyser spawns `geysermc:item_display_lit` or `geysermc:block_display_lit` for a held item with an override of block light 8 or more. They are the same entities without any models, but with `held_item_ignores_lighting`. The client ignores that for pots, shields, heads, and items that it draws with an attachable, like crossbows and tridents.

What Java draws in code, like chests, heads and golem statues, is in `code_models.json`: a list of boxes for each kind of block, with `from`, `to`, `rotation` and `faces` like in Java's models. `when` names the block states that have the box, like in Java's block state files. A box that Java's code unfolds has these instead of `faces`:

| Key | Value |
|-----|-------|
| `box_uv` | the pixel where the unfolded box starts in the texture |
| `texture_size`, `texture_height` | the width and height of the texture in pixels, without a height if it's a square |
| `texture`, `tintindex` | like those of a face in Java's models, but for all faces of the box |
| `without` | the face that Java leaves out |
| `scale` | how much Java shrinks the box, but not its texture |

The build fails if Bedrock doesn't have a texture. Then add its name to `block_textures.json`. The keys are regular expressions for Java's names, and an empty list means that displays have to hold the block or item, mostly because Bedrock has no such picture. If the build warns that a texture looks different and it's only drawn in another style, add it to `OTHER_STYLE` in `BedrockTextures`. The build stops if Java tints a block that `BlockTints` doesn't know.

| Bone | Applies | Set by |
|------|---------|--------|
| `orientation` | entity yaw and pitch, or the billboard | `transform` |
| `left` | translation, left rotation and scale | `transform` |
| `right` | right rotation | `transform` |
| `placement` | item display context, or a block display's corner | `item` / `block` |
| `model` | how far the model has to be turned | `transform` |
| `rightitem` | undoes how the client holds an item, from reverse engineering. The models have their `part_` bones instead | `hand` |

The client draws models an eighth of a pixel above the position of the entity, so `transform` moves `orientation` down by 0.125.

The `item` and `hand` animations are lookup tables: `anim_time_update` picks the keyframe. The keys of `hand` are the numbers in `held_items.json`: how the client holds the items that match a regular expression. All others are held like a block if they have a model that isn't flat, because older clients miss some textures, and flat if not. `stone` stands for all custom blocks, and `player_head` for heads with a skin, which are custom blocks too. The keys of `item` are the values of `geysermc:context`. The build writes them from the `display` of Java's item models.

`pre_animation` interpolates like Java does. It always reads the start, the durations, the yaw and the pitch, but the others only when Geyser changes `geysermc:revision`. The files of the other three display entities are made from `block_display.entity.json` when the pack is built.

Geyser and the pack have to agree on what is in these properties:

| Property (`geysermc:`) | Value | Written by | Read by |
|------------------------|-------|------------|---------|
| `start` | 8 times the delay of the interpolation in ticks, plus a counter from 0 to 7 so that every start is a change | `HeldDisplayEntity` | `pre_animation` |
| `billboard` | 0 fixed, 1 vertical, 2 horizontal, 3 center | `HeldDisplayEntity` | `pre_animation` |
| `light` | 0 for the light of the world, else 1 + block light + 16 times sky light | `HeldDisplayEntity` | `pre_animation` |
| `animation` | the ticks per frame, plus 1000 times the number of frames, plus 100000 times a bit for each texture that moves | `DisplayModelRenderer`, in `display_models.json` | `pre_animation` |
| `tint` | the color as RGB | `DisplayModelRenderer`, in `display_models.json` | `pre_animation` |
| `hand` | how the client holds the item, or the parts of the model to show, with a bit for each | `held_items.json` or `DisplayModelRenderer`, in `display_models.json` | `hand` or the render controllers |
| `context` | the Java display context id, plus 10 times the number of the item in `transforms` of `display_models.json` | `ItemDisplayEntity` | `item` |

### Killer bunnies

The killer bunny does not exist in Bedrock Edition. Nonetheless, this is primarily a simple texture swap. The "caerbannog" texture is the name of the texture in Java Edition, so that name has been used for consistency. This texture is added to the pack and the rabbit entity definition file. In order to construct the Molang query, the "Toast" rabbit must also be considered. In the event a rabbit is named "Toast", the texture is always overridden as the texture "Toast", including in the case of the killer bunny. Therefore, the query to select the texture is constructed with `q.is_bribed` being determined by Geyser:

```json
"textures": [
    "q.get_name == 'Toast' ? Texture.toast : (q.is_bribed ? Texture.caerbannog : Array.skins[q.variant])"
]
```

The texture required for this to be displayed can be retrieved during the compilation process.

### Offhand Animation

Both Java Edition and Bedrock Edition have offhand support, though Bedrock is very limited in its support. This includes the offhand attack animation. However, Bedrock has support for both custom animations and triggering custom animations from the server using the [AnimateEntityPacket](https://wiki.vg/Bedrock_Protocol#Animate_Entity). Whenever the server indicates that a player entity has swung their offhand, Geyser will indicate that Bedrock should play the offhand animation.

### Particles

The pack replaces many particles that are not displayed for various reasons. Some cannot be displayed due to Bedrock's lack of ability to spawn particles with data from required builtin variables. Others simply do not exist in Bedrock edition. The table below summarizes the particle changes implemented by this pack.

|   Java (`minecraft:`)   |  Bedrock (`minecraft:`) | Integrated Pack (`geyseropt:`) for legacy reasons |                                           Notes                                           |
|:-----------------------:|:-----------------------:|:-------------------------------------------------:|:-----------------------------------------------------------------------------------------:|
|          `ash`          |            -            |                       `ash`                       |                              Not present in Bedrock Edition                               |
|        `barrier`        |            -            |                     `barrier`                     |                     Present in Bedrock Edition, but not as a particle                     |
|         `bubble`        |  `basic_bubble_manual`  |                         -                         | Modified version of the basic_bubble_manual particle is used to spawn in all block types  |
|     `crimson_spore`     |            -            |                  `crimson_spore`                  |                              Not present in Bedrock Edition                               |
|    `damage_indicator`   |            -            |                `damage_indicator`                 |                              Not present in Bedrock Edition                               |
|     `enchanted_hit`     |            -            |              `enchanted_hit_single`               |                              Not present in Bedrock Edition                               |
|            -            |            -            |             `enchanted_hit_multiple`              |                  Used for playing multiple scattered particles on attack                  |
|         `flash`         |            -            |                      `flash`                      |                              Not present in Bedrock Edition                               |
|     `landing_honey`     |            -            |                  `landing_honey`                  |                              Not present in Bedrock Edition                               |
|      `landing_lava`     |            -            |                  `landing_lava`                   |                              Not present in Bedrock Edition                               |
| `landing_obsidian_tear` |            -            |              `landing_obsidian_tear`              |                              Not present in Bedrock Edition                               |
|        `nautilus`       |            -            |                    `nautilus`                     |                              Not present in Bedrock Edition                               |
|         `sneeze`        |            -            |                     `sneeze`                      | Part of Bedrock Edition as a variant of redstone dust (local use only in integrated pack) |
|      `sweep_attack`     |            -            |                  `sweep_attack`                   |                              Not present in Bedrock Edition                               |
|       `underwater`      |            -            |                   `underwater`                    |                              Not present in Bedrock Edition                               |
|      `warped_spore`     |            -            |                  `warped_spore`                   |                              Not present in Bedrock Edition                               |
|       `white_ash`       |            -            |                    `white_ash`                    |                              Not present in Bedrock Edition                               |

#### Sweep attack

Of note, the texture for the sweep attack particle is built using the GeyserIntegratedPackCompiler. This creates what is effectively a sprite sheet, and then the UV of the particle is animated from the particle definition. The UV animation in the particle definition is defined as follows:

```jsonc
{
  "uv": {
		"texture_width": 32, // defines texture width for UV purposes
		"texture_height": 256, // defines texture height for UV purpose
		"flipbook": {
			"base_UV": [0, 0], // notes the point on the UV map at which to start
			"size_UV": [32, 32], // notes the size of the UV emanating from the [+X, +Y] direction of the base_UV point 
			"step_UV": [0, 32], // defines the value by which the UV will be translated on each step, effectively our frame size
			"max_frame": 8, // defines the number of frames in our sprite
			"stretch_to_lifetime": true // defines the length of our UV animation as being equal to that of the particle's lifetime
}
```

The class for rendering the sweep attack texture can be found here: [SweepAttackRenderer.java](https://github.com/GeyserMC/GeyserIntegratedPack/blob/master/src/main/java/org/geysermc/integratedpack/renderers/SweepAttackRenderer.java)

### Phantoms

Because Geyser does not utilize the 1.17.40 subchunk system, phantom trail particles are attached to the player entity and fail to despawn when a phantom spawner is present. This seems to be related to how the client perceive the phantom "entity" attached to the spawner. This can be mitigated by adding an additional state to the phantom's animation controller, which ensures its trail particle is only played when the phantom is in motion.

```json
{
  "controller.animation.phantom.base_pose": {
    "initial_state": "default",
    "states": {
        "default": {
            "transitions": [
                {
                    "moving": "q.is_moving"
                }
            ],
            "animations": [ "phantom_base_pose" ]
        },
        "moving": {
            "animations": [ "phantom_base_pose" ],
            "particle_effects": [
                {
                    "effect": "wing_dust",
                    "locator": "left_wing"
                },
                {
                    "effect": "wing_dust",
                    "locator": "right_wing"
                }
            ]
        }
    }
  }
}
```

### Player skin parts

On Java Edition, you are able to toggle your cape and second skin layers. Bedrock Edition does not share this property. We're able to solve this by applying Java's player skin parts mask to the `q.mark_variant` query and checking the visibility with this formula in the player render controller and cape render controller:

```
math.mod(math.floor(q.mark_variant / 32), 2) != 1
```

Do note that Geyser does invert the bits - that way, on other servers without the GeyserIntegratedPack, `q.mark_variant` being 0 means that all parts should be shown. Java interprets 0 to mean all parts are invisible.

Also note that capes are technically possible to implement without the IntegratedPack, but this requires re-sending the skin data to Bedrock Edition which would be costly on performance and network usage.

### Shulkers

See https://github.com/GeyserMC/Geyser/issues/1412 for more context.

In Java Edition, when a shulker is invisible, their "box" will be invisible. In Bedrock Edition, no rendering changes occur. In this pack, this is simply fixed by adding a new render controller that toggles the part visibilities of the `base` and `lid` sections if the entity is invisible and `query.is_bribed` is enabled as a server-authoritative flag:

```json
"part_visibility": [
    { "*": true },
    { "lid": "!(q.is_invisible && q.is_bribed)" },
    { "base": "!(q.is_invisible && q.is_bribed)" }
]
```

### Skeleton horses

Skeleton horses can have saddles in Java Edition, but Bedrock Edition hides them. In this pack, the parts in the render controller hiding the saddle textures are changed to match the other horse models' behavior.

```json
"part_visibility": [
    { "*saddle*": "query.is_saddled" }, // Replaced from "false"
    { "SaddleMouthLine": "query.is_saddled && query.has_rider" }, // Replaced from "false"
    { "SaddleMouthLineR": "query.is_saddled && query.has_rider" }, // Replaced from "false"
    { "Bag*": false },
    { "MuleEar*": false }
]
```

Note that the V3 renderer present in the example resource pack is unused (as of 1.21.2).

### Spectral arrow entities

The glowing effect and the spectral arrow item and entities do not exist on Bedrock Edition. However, as the spectral arrow entity is just a retexture of a normal arrow, so by defining a new texture for the arrow entity and setting a query, we can tell Bedrock to replace the texture in the render controller:

```json
"textures": [
    "q.is_bribed ? texture.spectral : texture.default"
]
```

The texture required for this to be displayed can be retrieved during the compilation process.

### Spyglass animations

The spyglass does not display at all in the offhand on Bedrock edition. Consequently, when using /geyser offhand, the spyglass simply appears in the main hand. This is also true of Bedrock players viewing Java players with an offhand spyglass. The animation for offhand use of the spyglass also does not play properly. Multiple changes are required to remedy this.

The spyglass effectively functions as an attachable, but has no user-facing attachable definition. Nonetheless, many of the principles of attachables can still be applied.

Firstly, the spyglass geometry must be bound to offhand of the player when proper. This is possible with the 1.16.0 geometry format, which has the field "binding". The original spyglass binding expression only allows it to be bound to the mainhand or head. It is replaced with the following expression. The query `q.is_emerging` is set by Geyser specifically for OptionalPack when the client is using an offand item, and is therefore effectively a proxy for `q.main_hand_item_use_duration > 0`. The query `q.is_item_name_any` is then used to check which hand slot the spyglass resides in.

```json
{
  "binding": "q.item_slot_to_bone_name((q.main_hand_item_use_duration || q.is_emerging) > 0.0f ? 'head' : (q.is_item_name_any('slot.weapon.mainhand', 0, 'minecraft:spyglass') ? 'main_hand' : 'off_hand'))"
}
```

Next, the vanilla player animation controller must be modified to account for the possibility the spyglass is in the offhand.When in the mainhand, the hardcoded variable `variable.is_holding_spyglass` is used to check for the use of the spyglass in the mainhand, as a proxy for this in the offhand, using the Geyser specific query defined above, the following Molang expression is used to check for the use of the spyglass in the offhand. It is used at various points in the animation controller, including to engage the spyglass animation, cancel the bobbing animation, and cancel other item use animations.

```c
(q.is_item_name_any('slot.weapon.offhand', 0, 'minecraft:spyglass') && q.is_emerging)
```

The player animation itself must be modified to account for the axis flip of the players arm holding the spyglass on the opposite side. This simply requires flipping the Y and Z axis of rotation, as well as ensuring the slots are use of mainhand and offhand is properly distinguished.

```json

{
  "rightarm" : {
    "rotation" : [ 
      "q.is_item_name_any('slot.weapon.mainhand', 0, 'minecraft:spyglass') ? math.clamp(query.target_x_rotation - 105 - (v.is_sneaking ? 15 : 0), -170, 180)", 
      "q.is_item_name_any('slot.weapon.mainhand', 0, 'minecraft:spyglass') ? math.clamp(q.target_y_rotation - 15, -60, 90)", 
      "q.is_item_name_any('slot.weapon.mainhand', 0, 'minecraft:spyglass') ? 5.0"
      ]
  },
  "leftarm" : {
    "rotation" : [ 
      "q.is_item_name_any('slot.weapon.offhand', 0, 'minecraft:spyglass') ? math.clamp(query.target_x_rotation - 105 - (v.is_sneaking ? 15 : 0), -170, 180)", 
      "q.is_item_name_any('slot.weapon.offhand', 0, 'minecraft:spyglass') ? math.clamp(q.target_y_rotation + 15, -60, 90)", 
      "q.is_item_name_any('slot.weapon.offhand', 0, 'minecraft:spyglass') ? -5.0"
      ]
  }
}
```

Lastly, the spyglass animation must be modified to account for the spyglass being on the opposite side of the player's head. Unfortunately, the scoping animation cannot be used for this, as its triggering appears to be hardcoded on the client side. Instead, the holding animation is conditionally modified when `q.is_emerging` is true, meaning the spyglass is in use.

```json
{
  "spyglass": {
    "position": [ 
      "c.is_first_person ? 2.0 : (q.is_emerging ? 3.0 : 1.0)", 
      "c.is_first_person ? 25.0 : (q.is_emerging ? 27.0 : 22.0)", 
      "c.is_first_person ? -1.0 : (q.is_emerging ? -3.0 : 0.0)" 
      ],
    "rotation": [ 
      "c.is_first_person ? 58.0 : 0.0", 
      "c.is_first_person ? -48.0 : -90.0", 
      "c.is_first_person ? -44.0 : 0.0" 
      ]
  }
}
```

Unfortunately, the spyglass cannot actually be used in the offhand by Bedrock players, as the triggering of the first person "animation" for it is hardcoded on the client side. However, these changes allow the spyglass to be properly displayed when in the offhand of a Bedrock player, as well as when used in the offhand of a Java player. Furthermore, `q.is_emerging` could be utilized by other resource pack creators working with Geyser to identify if an item is being used in the offhand.


### UI modifications
Some inventories have added functionality on Bedrock, that does not exist on Java edition. For example, this includes:
- 2x2 crafting grid while in creative mode
- An option to rename maps in the cartography table
- Command block renaming or enabling/setting command block execution delays
- Structure block options such as load animations, ability to remove all blocks in selected area, and others.

To resolve these issues, this pack uses Json UI modification on these inventory UIs. Here's how:

`cartography_screen.json`
```json
{
  "text_box_panel": {
    "ignored": true
  }
}
```

This hides the renaming field in the cartography table that cannot be used. This does not modify the textures or functionality, 
but instead just alters the visual appearance for Bedrock players.

Hiding the 2x2 crafting grid is a bit more involved. We have to use bindings to only conditionally hide the 2x2 grid when we are in creative mode:
`inventory_screen.json`
```json
{
  "crafting_panel_2x2": {
    "modifications": [
      {
        "array_name": "bindings",
        "operation": "insert_front",
        "value": {
          "binding_name": "(not #is_creative_mode)",
          "binding_name_override": "#visible"
        }
      }
    ]
  }
}
```

This uses the `#is_creative_mode` binding, and applies it to the crafting panel. Note that we insert this modification into the bindings array
instead of directly modifying the UI - this allows the GeyserIntegratedPack to stay compatible with other resource packs that modify this screen.

### Structure block texture changes (MCPE-48224)

Bedrock edition is currently wrongly assigning textures to the load, save and corner structure block modes. The `terrain_texture.json` file fixes this by
putting the textures in the correct order. 

See https://bugs.mojang.com/browse/MCPE-48224 for the associated bug report.

### Cherry fence gate sound fix (MCPE-168021)

Likely due to a copy and paste mistake as the bamboo and nether wood fence gates have 4 sounds, the Bedrock Edition default resource pack defines opening and closing a Cherry Fence Gate to have four sounds as seen below:

```json
"open.cherry_wood_fence_gate" : {
    "category" : "block",
    "max_distance" : null,
    "min_distance" : null,
    "sounds" : [
      "sounds/block/cherry_wood_fence_gate/toggle1",
      "sounds/block/cherry_wood_fence_gate/toggle2",
      "sounds/block/cherry_wood_fence_gate/toggle3",
      "sounds/block/cherry_wood_fence_gate/toggle4"
    ]
},

...

"close.cherry_wood_fence_gate" : {
    "category" : "block",
    "max_distance" : null,
    "min_distance" : null,
    "sounds" : [
      "sounds/block/cherry_wood_fence_gate/toggle1",
      "sounds/block/cherry_wood_fence_gate/toggle2",
      "sounds/block/cherry_wood_fence_gate/toggle3",
      "sounds/block/cherry_wood_fence_gate/toggle4"
    ]
},      
```

This `toggle4` sound does not exist in Bedrock Editions's default resources, meaning that sometimes the Cherry Fence Gate can play no sound.

Both Java and Bedrock don't have this sound, so GeyserIntegratedPack fixes this by redefining these sound events, and removing `toggle4` from the `sound_definitions.json` as seen below:

```json
"close.cherry_wood_fence_gate": {
  "category": "block",
  "max_distance": null,
  "min_distance": null,
  "sounds": [
    "sounds/block/cherry_wood_fence_gate/toggle1",
    "sounds/block/cherry_wood_fence_gate/toggle2",
    "sounds/block/cherry_wood_fence_gate/toggle3"
  ]
},
"open.cherry_wood_fence_gate": {
  "category": "block",
  "max_distance": null,
  "min_distance": null,
  "sounds": [
    "sounds/block/cherry_wood_fence_gate/toggle1",
    "sounds/block/cherry_wood_fence_gate/toggle2",
    "sounds/block/cherry_wood_fence_gate/toggle3"
  ]
}
```

See https://bugs.mojang.com/browse/MCPE-168021 for the associated bug report.
