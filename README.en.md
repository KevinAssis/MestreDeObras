# Mestre de Obras

[Português](README.md) · English

Mestre de Obras is a mod for **Hytale 0.8.3** that lets agents build and edit with natural language. It includes a stdio MCP server and a local model client. The agent can use the block you are looking at, the floor beneath you, or your Creative selection as a reference. The bundled natural-language client is tuned for Portuguese. The examples keep the Portuguese commands and prompts you can copy into the game.

## Installation

The ZIP from the [latest release](https://github.com/KevinAssis/MestreDeObras/releases/latest) includes the JAR, `mcp.py`, `natural.py`, and both language editions of this guide. Extract it and keep the two Python scripts together. When upgrading, replace the old JAR and restart the agent with the new `natural.py`.

1. Put the package's `mestre-de-obras-*.jar` into `mods/` on a server or `UserData/Mods/` for singleplayer. Enable the mod in the world settings. With the Flatpak launcher, the default path is `~/.var/app/com.hypixel.HytaleLauncher/data/Hytale/UserData/Mods/`. The launcher's **User Data** button opens that installation's folder. [Hytale mod installation](https://docs.hytale.com/creating-content/asset-packs/)
2. In the world, run `/mestredobras` as an operator or a player with `buildmcp.use`. Run `/mestredobrasoff` to unlink. Disconnecting also revokes the link.
3. Start the local client in a terminal or register the MCP server with your agent. If singleplayer pauses while the terminal has focus, return to the game so the server can process the request.

The plugin and scripts communicate through `~/.hytale-build-mcp`, a directory with permissions `0700`. Run the game and client as the same OS user. For multiple servers, set a different absolute `HYTALE_BUILD_MCP_DIR` for each server and its client. Each server links one player at a time.

### Natural language with a small model

```bash
python3 natural.py 'Faça uma parede de pedra de 9 blocos de largura por 4 de altura'
python3 natural.py --apply 'Faça uma ponte de madeira com largura 5, altura 4 e comprimento 20, com corrimão de pedra'
python3 natural.py --translate-only 'Faça uma esfera oca de basalto com diâmetro 9 em x=100 y=70 z=-20'
```

The client previews the interpreted operation, bounds, change count, and cost by default. Use `--apply` to authorize execution after the preview and `--overwrite` to allow construction in occupied blocks. Obstacles and insufficient materials can block execution. A preview of a native command shows Hytale's help for it.

The client defaults to `qwen2.5-coder:1.5b` in Ollama. If Ollama is unavailable, it can use the cached model with `llama-completion` on four CPU threads. Pass `--gguf /path/to/model.gguf` to point to a GGUF or `--model model:tag` to select another Ollama model. The GGUF fallback uses the Qwen2.5 ChatML format. Use `--translate-only` to inspect the model's output without opening Hytale.

Small models work best with one goal per request, explicit dimensions, and known materials. For a village, specify each structure and destination, or use an agent that can break the project into MCP calls. The Hytale server handles inventory accounting, formulas, and geometry.

### In-game requests

On the machine running the world server, start the agent.

```bash
python3 natural.py --serve
```

- Run `/obra faça uma parede de pedra de 5 blocos de largura por 3 de altura` to preview a wall. Check the area in chat and run `/obraaplicar` to confirm.
- Run `/obras` or press **Alt+J** to open the panel. It accepts multiline requests up to 1,500 characters and shows the preview and **Aplicar plano** (Apply plan) button. Change the shortcut in Hytale's **Settings → Controls**.

The panel preserves the original request and offers an answer field when information is missing. Material questions also show clickable choices. In chat, use `/obraresponder 2` to choose the second option or `/obraresponder pedra` to answer with text. To let the agent choose, click **Escolha por mim** (Choose for me) or say **qualquer bloco** (any block). In Adventure, the agent tries materials the inventory can afford.

Both panel fields support multiple lines. Click **Gerar prévia** (Preview) to submit the request or **Responder** (Reply) to continue a question. To submit with Enter, use `/obra` and `/obraresponder` in game chat.

Once the operation is known, selecting a material or supplying the missing wall dimensions uses the interpreted plan without another model call. Open-ended follow-up answers can trigger a call containing the original request and prior answers.

Commands require `buildmcp.use` or operator status and link the player to the local agent. The game captures your position and aim when you submit the request. The preview reports cost, affected blocks, and model time. World edits from this panel require confirmation. The full tool set remains available through MCP.

Use `--timings` on the command line to log timing in milliseconds. [Benchmarks with the Hytale client open, in Portuguese](PERFORMANCE.md)

### MCP clients

For clients that support `mcpServers`, register the absolute path to `mcp.py`.

```json
{
  "mcpServers": {
    "mestre-de-obras": {
      "command": "python3",
      "args": ["/path/to/mestre-de-obras/mcp.py"]
    }
  }
}
```

| Tool | What it does |
| --- | --- |
| `context` | Reads the world, game mode, player position, look vector and targeted face, floor below the player, and Creative selection. Targeting reaches 32 blocks. `near_player` and `near_target` summarize common blocks and empty cells in 3×3×3 samples. The target sample is available when you are looking at a block. |
| `blocks` | Searches block IDs by substring and returns display names when available, along with planner compatibility. Example `{"query":"basalt"}`. |
| `inspect` | Lists the most common blocks in an area. |
| `plan` | Calculates changes, obstacles, cost, and Adventure `missing_materials`. Returns a `plan_id` valid for five minutes or until another preview is created. |
| `apply` | Applies a plan after checking the world, game mode, observed blocks, and inventory again. |
| `undo` | Undoes up to eight recent MCP edits in Creative. History stays in memory while the player is linked. |
| `native` | Lists permitted BuilderTools commands registered in Creative. Pass `help:true` for usage. Example `{"command":"rotate","help":true}`. |

### Build and edit operations

- **Blocks and regions** — `place`, `box`, `replace`, `remove`, `walls`, and `remove_walls`. For one straight wall, use `box` with one horizontal dimension of 1. The wall operations affect the four vertical faces. Use `match` for the old material when replacing or as an optional filter when removing.
- **Geometry** — `line`, `sphere` (an ellipsoid with unequal dimensions), `cylinder`, `pyramid`, and `box`. Volumetric shapes accept `hollow:true` for a shell one block thick.
- **Transformations** — `copy` duplicates solid blocks. `scale` stretches or shrinks a region to the requested size by axis and preserves the sampled cell's material and rotation. By default, it anchors to the minimum corner and removes blocks left outside the new bounds. Pass `at` for a resized copy.
- **Structures** — `cabin` has door and window openings and a roof, `tower` has battlements, `bridge` has piers and railings, and `stairs` builds staircases. Bridges and stairs run along +Z. Cabins, towers, and bridges accept `accent` for the detail material.
- **Formulas** — `formula` fills cells where the expression evaluates to zero or less. `heightmap` fills up to the computed height. Variables `x`, `y`, and `z` start at zero at the minimum corner. The grammar accepts numbers, `pi`, parentheses, `+`, `-`, `*`, `/`, `%`, `^`, `sin`, `cos`, `abs`, `sqrt`, `floor`, and `ceil`.
- **Native editor** — The command catalog includes selections, clipboard, cut, rotate, mirror, repeat, extrude, masks, native history, prefabs, and brushes. The game runs commands with the player's permissions and shows results in chat. Gestures and controls exclusive to the Creative UI still require integration.

`from` and `to` are inclusive corners. `at` and `size` give an origin and dimensions `[X,Y,Z]`. New construction can use a Creative selection or the default origin three blocks ahead on the horizontal plane. Removing and replacing blocks requires explicit bounds or a selection. For `copy` and `scale`, supply the source region with `from/to` or use a Creative selection.

Example `plan` arguments:

```json
{"op":"walls","at":[24,80,12],"size":[9,4,7],"block":"Rock_Stone"}
{"op":"scale","from":[24,80,12],"to":[32,83,18],"size":[14,4,7]}
{"op":"replace","from":[24,80,12],"to":[32,83,18],"match":"Soil_Dirt","block":"Rock_Stone"}
{"op":"heightmap","at":[24,80,12],"size":[20,10,12],"block":"Rock_Stone","expression":"4+2*sin(x/3)+cos(z/2)"}
```

### Tunnels, caves, and railways

- **`tunnel`** connects `from` to `to` at the level of the first open block above the floor. Pass up to 12 intermediate `via` points to guide the interpolated curve. The default profile is `arched`. Use `profile:"flat"` for a flat ceiling. Set the cross-section with `width` and `height`, line walls and the ceiling with `block`, or add a floor with `floor`.
- **`cave`** excavates connected chambers in `at/size`, `from/to`, or the Creative selection. Set the chamber count with `rooms` and the number of required solid layers overhead with `cover`, which defaults to two.
- **`railway`** places native straight, curved, and sloped rails. `from`, `via`, and `to` use rail height. Set `floor` for the railbed, `grade_run` for the minimum horizontal distance between rises of one block, and `clearance` for headroom. With `floor` and `support_depth`, the route can build supports down to solid ground. Pass `excavate:true` to clear ordinary blocks along the route, or use `--overwrite` in the local client. Adjust the intermediate points if the rails lack a piece for a tight turn or steep slope.

```json
{"op":"tunnel","from":[12,70,12],"to":[32,71,26],"via":[[24,70,12]],"width":5,"height":5,"floor":"Rock_Stone_Brick"}
{"op":"cave","at":[12,54,12],"size":[24,12,14],"rooms":3,"cover":3}
{"op":"railway","from":[12,70,12],"to":[30,71,22],"via":[[30,71,12]],"floor":"Rock_Stone","grade_run":4}
```

Routes use explicit coordinates. Add intermediate points to go around obstacles. The planner picks native rail variants and rotations based on the endpoints of each piece. [Hytale rail configuration](https://docs.hytale.com/api/com/hypixel/hytale/protocol/RailConfig)

### Custom formulas

The player or agent can supply an `expression` of up to 160 characters in a `plan` call, using the grammar above. Coordinates are local to the region's minimum corner. Invalid expressions and non-finite results are rejected during preview.

- `formula` fills cells where the expression evaluates to zero or less. Set `match:"air"` to fill gaps only.
- `carve` removes blocks using the same rule. Set `match` to restrict removal to one material.
- `heightmap` uses the result as a height. To give the local client an exact expression, pass `--expression` with a request for formula placement, carving, or a heightmap.

```json
{"op":"formula","at":[20,64,20],"size":[9,9,9],"block":"Rock_Stone","match":"air","expression":"(x-4)^2+(y-4)^2+(z-4)^2-16"}
{"op":"carve","at":[20,64,20],"size":[9,9,9],"expression":"(x-4)^2+(y-4)^2+(z-4)^2-16"}
```

### Requests about what you see

| Request | How the mod locates the edit |
| --- | --- |
| Replace this roof with dark wood | Aim at a roof tile. `replace_roof` follows connected tiles within the search limit and preserves their rotations and compatible variants, including corners. If the area has several tile families, supply the old one as `match` or select a smaller area. If you omit the new material, the client asks for it. |
| Fix these roof tile rotations | `align_roof` changes a tile when two opposite neighbors of the same variant agree on orientation. The preview counts tiles without agreement. |
| Remove one layer of ground where I am standing | `level_ground` starts under your feet and lowers the edge-connected layer of exposed soil or grass at the same height. It stops at air, elevation changes, and other materials. The preview is rejected if the layer extends beyond 16 blocks per axis from the starting point or exceeds 512 cells. For a rectangular cut, use `lower_floor` with `at` and a `size` one block high. |
| Remove the door in front of me | `remove_door` uses the native door you are looking at. You can aim at any part of the door, and the game resolves its base. The preview counts the door once. |
| Destroy this tree | Aim at the trunk or a branch. `remove_tree` looks for a trunk rooted in soil, follows connected wood, and collects leaves within four steps of that wood. It rejects oversized trees and ambiguous connections it detects. |
| Replace the corners of this building with pillars | `corners` uses the construction's bounds or the Creative selection. It replaces existing blocks in the four outer columns while preserving roof tiles. The local client uses a stone brick pillar if no material is specified. |
| Take down this wall | `remove_wall` follows blocks of the same type in a vertical plane starting from the targeted block. To control the extent, pass a region one block thick. |
| Open a window in this wall | Aim at the side of the wall, near the center of the opening. `wall_opening` cuts a two-block-wide, one-block-high opening by default. For other dimensions, say “Abra uma janela de 3 por 2 nesta parede”. The cut requires a one-block-thick wall, a solid border, and free space behind it. |

Common edits accept `reference:"look"` or `reference:"ground"`. Pass the position from `context` as `expected_anchor` to detect changes in aim or floor before previewing. After preview, `apply` uses recorded coordinates and rejects the plan if observed blocks have changed. The automatic wall and roof searches extend up to 12 blocks per axis from the target and inspect up to 768 connected blocks. Select an area or provide bounds for larger or ambiguous shapes.

### Inventory and region limits

In **Adventure**, the mod reports how much of each item the operation needs, how much is available, and how much is missing. It counts the hotbar, storage, backpack, and utility slots. Each new block consumes its corresponding item. Identical blocks already in place cost nothing. Breaking or replacing blocks returns their configured loot to the inventory, with overflow dropped near the player. The `apply` response shows `recovered` and `dropped`. Recovered items are available for the next build. You can apply the preview after restocking if the area is still valid. Adventure edits check server placement and break events. Manual breaking follows Hytale's loot rules. [Hytale block harvesting API](https://docs.hytale.com/api/com/hypixel/hytale/server/core/modules/interaction/BlockHarvestUtils)

In **Creative**, MCP edits and available native commands have no inventory cost. Use the native editor for block states, containers, multi-cell blocks, fluids, and other edits that require Hytale's own editing API.

The planner works in loaded sections up to 128 blocks from the player along each axis. It examines up to 32,768 cells per region and applies up to 8,192 changes at once. Obstacles block the plan by default. Pass `overwrite:true` to allow deliberate overlap where the operation supports it.

## Build from source

Use JDK 25, Python 3, and the Hytale 0.8.3 `HytaleServer.jar`. The build script compiles and packages the plugin without downloading libraries.

```bash
export HYTALE_SERVER_JAR="/path/to/HytaleServer.jar"
scripts/build.sh
```

You can also build with `./gradlew build`. The bridge uses [MCP tools over stdio](https://modelcontextprotocol.io/specification/2025-06-18/server/tools). The Java API comes from the local game installation. [Official Hytale reference](https://docs.hytale.com/)
