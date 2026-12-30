## 1.0.19

- Show a gold beacon for highlighted machines and a pink one for pattern providers more than
  48 blocks away. A diamond marks the exact target through walls and beyond terrain render distance.
- Set `highlight.beaconDistance` in the client config to adjust the threshold or use `0` to disable
  beacons. The normal outlines and highlight timer still apply. Only the client needs this update.

## 1.0.18

- Press P over a recipe to highlight every provider offering that exact pattern, even when the step
  is waiting, finished, or has no machine label. Shift keeps the crafting screen open.
- Right-click a recipe and choose **Pattern providers** to pick one location, or open **Providers**
  in the header to inspect and highlight providers for the whole job. Cable parts show their face.
- Provider locations use an optional, on-demand lookup. Update both sides for this feature.
  Older clients and servers remain compatible on protocol 9.

## 1.0.17

- Keep the selected mixer visible as queued when a pattern provider sends inputs to one of several
  adjacent machines of the same type and that machine is still running another recipe.
- Remember recent ingredient pulls through an interface subnet so a toggle bus can switch away
  before the next scan. The EBF's live recipe still has to match the pattern.
- Show a busy machine's current percentage in game and in the browser. Its timer does not advance
  a crafting step that the selected CPU has yet to dispatch.
- Update the server for machine tracking and the client for the new timer display. Both changes
  work independently with older builds on protocol 9.

## 1.0.16

- Fix missing machine labels for GregTech chance outputs when an AE2 pattern uses an estimated
  yield, such as 100 Wither Roses for one Withering Powder.
- Match the requested chance output and all consumed ingredients in proportion. Guaranteed outputs
  still require the encoded output ratio. AE2 continues to determine outstanding and returned amounts.
- Install this fix on the server. Older clients remain compatible through protocol 9.

## 1.0.15

- Click **Web** in Crafting Status to keep watching the selected CPU after closing the Minecraft
  screen. Stay in the world and keep the game running.
- Select a CPU in the browser's left panel to follow a different job. The in-game selection and
  crafting controls stay separate. Opening Web directly on a CPU monitors that CPU alone.
- Install this version on the client and server for background monitoring. On older servers,
  selecting a CPU in the browser switches the open Minecraft screen too. Protocol 9 and optional
  installs are unchanged.

## 1.0.14

- Open **Web** from Crafting Status to follow the same primary machine in the browser and in game.
  The tree, list and machine details follow the running recipe as it moves between controllers,
  even when the active machine has no progress timer.
- Keep faults on other machines in the details panel. Idle, unloaded and switched-off machines
  show their actual state. Only a machine running other work can show as busy or queued.
- Install this update on the client. Existing protocol 9 servers work without an update.

## 1.0.13

- Match the browser monitor to the in-game crafting screen. Show the CPU list beside the tree,
  use Lattice's colours and draw square recipe cards, machine strips and right-angled connections.
- Show item and fluid sprites from the client's loaded resources, used byproducts and the amounts
  still needed on each connection. Switch between Classic, Dracula and Nord in the browser.
- Client-only update. Existing protocol 9 servers and the AE2-only grid remain supported.

## 1.0.12

- Open a read-only crafting monitor in your browser with **Web** on the client. Pan, zoom and
  search the live tree, inspect machine progress and missing ingredients, or switch to a list.
- View AE2's synced item counts and terminal CPU summaries even on servers without Lattice.
  Detailed recipes and machines use the existing Tree view. Keep the crafting screen open for updates.
- Show the machine running the recipe first on the crafting tree and in the machine chooser.
  The progress bar, hover and click-to-highlight follow it when work moves to another machine.
- Keep secondary machine faults visible in the tooltip and chooser without marking a running
  recipe as stalled. If no machine is confirmed working on the recipe, faults still take priority.
- The listener starts only on request, binds to 127.0.0.1 and stops on logout or Shift-click.
  No server update is needed. Protocol 9 and optional installation on either side are unchanged.

## 1.0.11

- Find GregTech ME Stocking Input Buses and Hatches on an interface subnet, including a second
  interface exposed to a Storage Bus on the consuming network. Recheck active jobs as toggle buses
  switch which controllers can pull ingredients.
- Treat MegaCells ME Cell Docks as storage buffers. They stay out of machine lists and counts.
- Show the controller after its running recipe matches the pattern. A shared bus or a second hatch
  does not count the same EBF twice, and the AE2 outstanding amount stays per pattern.
- Prioritize machines running the current step so earlier idle controllers cannot fill the eight
  available slots and hide the EBF taking the next turn.
- Update the server for this fix. Protocol 9 and optional installation on either side are unchanged.

## 1.0.10

- Show directly connected machines of the same recipe type while a pattern is still to do. For example,
  an HV Machine Hull can show both assemblers busy making cables. Hover shows their current work.
- Keep the hull's count and progress separate. Once AE2 sends the pattern, only confirmed machines
  remain associated. Shared subnets, P2P routes and multiblock hatches keep their existing checks.
- Update the server for this fix. Older Lattice clients can display the preview using protocol 9.

## 1.0.9

- Select the reported machine's tier in GregTech EMI hover cards instead of always using the recipe's
  minimum tier. For example, an LV recipe running in an HV machine now opens the HV overclock preview.
- Read the tier from the machine item's definition already available on the client. Scope the selection
  to each Lattice hover so machines sharing a recipe do not affect each other or ordinary EMI browsing.
- Keep the recipe default for unknown/untiered machines, including multiblocks whose energy hatch tier
  cannot be determined from their item. Progress still follows the server snapshot; energy and duration
  inside the card use GregTech's overclock preview, not additional live machine telemetry.
- Client-only fix; no server update or protocol change is required. EMI and GregTech remain optional.

## 1.0.8

- On Linux, atomically install verified automatic updates while the game/server is running, so
  Pterodactyl and other containers do not need an updater helper to survive shutdown. The running mod
  continues using its loaded JAR; the installed update activates on the next launch.
- Keep a verified backup before replacement and track the version/hash now on disk across two-hour
  checks. Retry a pending installation after failure without needing to download it again that session.
- Write timestamped updater startup, download, installation and failure messages to
  `mods/.lattice-updates/updater.log`, including when the main logger has shut down.
- Retain the post-exit helper on other platforms for loaded-JAR locks. Automatic updates remain off
  by default; protocol 9, optional installation and independent client/server updates are unchanged.

## 1.0.7

- Resolve every controller attached to a shared GregTech multiblock input hatch/bus, including
  block-shared EBFs and multiblock pattern providers. Previously only the first controller was inspected.
- Check each controller's active recipe independently using consumed inputs, fluids and output ratios.
  Only confirmed controllers become associated with a shared-route pattern; keep each controller's
  progress separate and retain the recipe's single outstanding-output count.
- Deduplicate repeated controller routes and keep partially resolved/unloaded routes ambiguous, so a
  missing controller cannot make its sibling look like a dedicated destination.
- Server update required; existing clients receive multiple machines through unchanged protocol 9.
  Optional installation and saved tracking compatibility are unchanged.

## 1.0.6

- Show the server's installed Lattice version and the latest compatible published release in a join
  notice when the server is outdated, even if the client is already current. Read Forge's existing login
  metadata so older Lattice servers work without an update; skip missing or unrecognized versions.
- Share one two-hour release metadata cache between client and server notices, including failed checks.
  Respect `updates.notifyOnJoin`, discard checks from disconnected sessions, and suppress repeated server
  notices for the same address/installed version/release during a game launch.
- Client-only feature; no new channels or packets. Base protocol 9 and independent updates are unchanged.

## 1.0.5

- Add a client chat notice with a download link when joining a multiplayer server with an older Lattice
  version than this fork's latest compatible published release. Enabled by default; disable with
  `updates.notifyOnJoin` in `config/ae2lattice-client.toml`. Checks run in the background, fetch metadata
  only and cache results/failures for two hours. Show each newer version once per game launch and discard
  responses from disconnected sessions. Works with older servers and servers without Lattice.
- Check for opted-in automatic updates every two hours instead of six. Automatic installation remains
  off by default and independent of client notices; startup and bounded shutdown checks remain.
- Replace upstream Modrinth/CurseForge publishing with GitHub Releases for PolyAnthi/ae2-lattice.
  Build/test on Windows and Linux for branches, PRs and releases. Publish the tested JAR and SHA-256
  on pushes to main, via a version tag or the manual Release workflow. Main pushes with an already-published
  version build/test and skip publishing successfully. Validate the changelog, tag, packaged version and
  updater compatibility metadata; never overwrite a published release. Remove unused upstream publishing config.
- Keep protocol 9, independent client/server updates and saved tracking compatibility unchanged.

## 1.0.4

- Show a destination before its recipe starts when a fully resolved interface/storage-bus or tunnel route
  reaches only one controller. Deduplicate input buses/hatches; multiple destinations and incomplete
  routes still require recipe evidence. This fixes missing to-do EBF previews on a dedicated subnet.
  Server update required; existing clients benefit through unchanged protocol-9 snapshots.
- Add optional automatic updates, disabled by default in `config/ae2lattice-updates.toml` (`updates.enabled`).
  Independently check this fork's published stable GitHub releases on client/server startup, every six
  hours and at shutdown (bounded to 20 seconds). Require a newer numeric version, exact Forge 1.20.1
  asset, GitHub SHA-256 and compatibility manifest.
- Stage verified downloads without changing the running mod. At JVM shutdown, launch a small JDK-only helper
  that waits for the parent to exit, verifies both files, preserves a backup and atomically replaces only
  the loaded Lattice JAR. Keep its filename to prevent duplicate mods. Use a hidden Java process on Windows.
  Failed checks/downloads leave the installed mod intact; no release or no opt-in means no replacement.
- Base protocol 9, optional installation on both sides and saved tracking data remain compatible.

## 1.0.3

- Batch graph and dot-grid rendering, and skip off-screen cards, connections and item animations.
  Adapted from upstream commit `e078b0f` by aaronmahlke; no developer benchmark is included.
  Preserve drawing order for AE2 fluid icons and other custom key renderers that draw immediately.
- Account for full byproduct-card height, machine chips, focus visibility and actual connection routes
  when culling. Reuse connection geometry for drawing and hover detection within each frame.
- Hide tiny graph labels and dense dots at far zoom. Text thresholds include Minecraft's GUI scale;
  icons, status colours and full hover details remain available. Set `view.simplifyZoomedOut = false`
  in the client config to keep all labels and dots at every zoom.
- Client rendering update only. Server behaviour, base protocol 9 and existing compatibility are unchanged.

## 1.0.2

- Declutter recipe hovers with a single progress-count line and shorter pattern headings. Keep the
  full pattern, waiting reasons and machine problems visible; hold Shift for diagnostics and shortcuts.
- Keep machine hovers focused on status and the current recipe. Hold Shift for live inventory,
  coordinates, distance and dimension. Recipe progress animations still follow the machine.
- Shorten missing-input hovers while retaining exact shortfalls; Shift explains how they are counted.
- Client-only UI update. Server/common code and base protocol 9 are unchanged; existing servers work.

## 1.0.1

- Show AE2's synchronized `Can't Store Contents!` warning before any last-job summary or completion
  animation, instead of claiming the CPU is free while it still holds contents ME storage cannot accept.
  Client-only correction; no server or protocol change needed.
- Keep confirmed machine destinations visible when they run another recipe, with busy/queued status.
  Reuse destination evidence for the same pattern from other active CPUs on the same grid, limited to
  known routes and matching dimension/position. Keep each job's counts and current-work attribution separate.
  This server fix uses existing protocol-9 snapshots and benefits older clients too; no new channel is needed.
- Show consumed secondary outputs on their recipe card, with separate connection ports and routes for
  multiple ingredients from the same recipe. Keep unused byproducts in the pattern hover and preserve
  recipe-specific machine counts. Fit, focus, and card spacing include the extra output rows. Client only.
- Add a client-only waiting label below to-do cards without a reported machine. Count distinct encoded
  ingredients short of one craft using the CPU's ready stock; hovering lists exact shortfalls and
  distinguishes missing machine data from provider entries hidden by the client. Keep reported busy
  machines and their current-recipe previews even when this step's ingredients are not ready.
- Strip embedded Minecraft colour/style codes from copied patterns and raw-resource totals.
- Flush and clear the previous UI layer's depth before drawing popups and machine panels, so graph
  item icons cannot show through their backgrounds, including nested machine hovers.
- Exclude AE2/ExtendedAE pattern providers from machine destinations, cached associations and counts.
  Keep real Molecular Assemblers and GregTech controllers. Filter legacy server entries on the client
  as well; the server correction also benefits older clients without changing protocol 9.
- Add a machine chooser on `+N` / right-click, plus distance and dimension in machine hovers.
- Add EMI `R`/`U` shortcuts on hovered recipe cards, connections and raw-resource rows, exact connection
  quantity tooltips at normal UI size, and pattern-to-clipboard via right-click or `Ctrl+C`.
- Add an optional raw-resource calculation for the full requested craft or one selected pattern run.
  Check encoded network patterns recursively even for stored intermediates; use batch quantities and
  available surplus, account for returned tools, and disclose alternative routes. Report loops/limits
  without mislabelling intermediates as raw or presenting partial totals as complete.
- Add optional Suspend/Resume controls that pause only new CPU dispatches, preserving machine output
  insertion. Persist suspension separately in Lattice's version-1 tracking metadata, defaulting to false
  for old/absent data. Older builds ignore the new metadata field.
- Negotiate raw resources and crafting control on separate optional capability channels. Keep protocol 9,
  existing packet IDs and bytes unchanged; send extensions only to peers advertising them. Validate
  requests against the player's current crafting menu, selected CPU and job ID.
- Follow MAE2 Pattern/Item/Fluid Multi-P2P outputs to the actual machines, including multiblock controllers,
  chained tunnels, and storage-bus subnet routes. Match tunnel type, frequency, direction, and active network;
  deduplicate destinations and retain recipe-specific machine attribution. Also handle ordinary item/fluid
  P2P and MAE2 Pattern P2P routes. Server update required; protocol 9 and client compatibility are unchanged.
- Hover a recipe card to see its pattern inputs and outputs with item/fluid icons and full per-craft
  quantities, including byproducts. Uses existing pattern snapshots; only the client needs updating.
- Click a recipe card to highlight it and show only that step and its upstream recipes/materials.
  Click another visible card to change focus, or the background to restore the full tree. Focus survives
  live updates; Fit frames the visible branch, and dragging/machine clicks keep their existing actions.
  Client update only; no network or server changes.
- Fix blank crafting trees caused by dependency loops stretching the layout across empty columns.
  Keep cyclic recipes together and let Fit show every card in large graphs, with smooth zooming
  afterwards. Client update only; server data and protocol 9 are unchanged.
- Fix shared-subnet machine counts: require a matching current recipe before associating a subnet
  destination with a step, comparing consumed inputs, fluids, and amounts relative to the primary output.
  Keep confirmed associations through idle pauses, exclude machines running different recipes, and
  deduplicate multiblock controllers by dimension and position. Server update only; protocol 9 is unchanged.
- Sync recipe-hover progress animations to the hovered machine's reported progress instead of the
  recipe viewer's repeating demo timer. Scope the change to Lattice's hover, support EMI/LDLib/ModularUI,
  and keep paused recipes visible. Client update only; the protocol and server data are unchanged.
- Add saved client themes: Classic, Dracula, and Nord. Cycle with the theme button or `T` in tree view.
  Apply the palette to cards, machine chips, CPU selection, tooltips, and job summaries.
- Replace hardcoded gold status text with colours checked for 4.5:1 contrast against each themed surface.
  Pulse card borders rather than washing out text when machine outputs return.
- Keep themes local to the client; no server update or network protocol change is required.
- Preserve mixed-version compatibility with protocol-9 clients and servers. Negotiate unknown-count
  display support on an optional capability channel; older clients receive their legacy item total
  when recipe history is missing, instead of an unsupported negative count.
- Track "in machine" output counts per recipe on the server, including partial returns and large batches.
  Identical returned outputs are credited in dispatch order because AE2 does not identify their source recipe.
- Save recipe output tracking with the crafting CPU so counts survive restarts and chunk reloads.
  Jobs without saved tracking show unknown recipe counts until their untracked outputs return.
- Use recipe-specific "in machine" counts in client tooltips and status colours as well as cards.
- Fix recipe cards and tooltips sharing "to do" counts when multiple recipes produce the same item.
  Counts now use each recipe's remaining runs and output amounts; only a client update is needed.
- Advertise Lattice as optional for clients in Forge's server compatibility display.
- Only accept tree subscriptions and send snapshots for clients that have the Lattice network channel.
- Document optional client installation and the server requirement for live tree data.

## 1.0.0

First public release.

- Live crafting tree on AE2's Crafting Status screen (Tree / Grid toggle, remembered)
- Real machine status and progress for GregTech CEu, furnaces and AE2 molecular assemblers
- Subnet setups followed to the real machine; anvil names shown
- Machine panel with slots, tanks and the running recipe (EMI recipe box when available)
- Click a machine to highlight it in the world
- Correct handling of machines shared between steps and between CPUs
- Item animations, job-finished celebration and summary
- AE2-style CPU list and tooltips
