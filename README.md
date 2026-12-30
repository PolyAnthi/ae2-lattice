<p align="center"><img src="docs/icon.png" width="96"></p>
<h1 align="center">Lattice for AE2</h1>

![Lattice crafting tree](docs/tree.png)

A live, animated **crafting tree** for Applied Energistics 2 crafting CPUs.

AE2's crafting status is a flat grid of numbers. Lattice shows the same job as a tree: every step, how it
connects, which machine is working on it, and what that machine is actually doing right now.

## Features

- **Tree view** on AE2's Crafting Status screen - toggle with the **Tree** button, back with **Grid** (or `G`).
  Remembers which view you used last (configurable).
- **[Browser monitor](#browser-monitor)** for a second screen. Follow a live tree, switch CPUs and
  search item counts. With Lattice 1.0.15 on both sides you can close the in-game crafting screen.
- **Client themes**: Classic (light), Dracula, and Nord. Click the theme name in the tree toolbar
  or press `T` to cycle; the choice is saved locally. Status text uses colours chosen for its background,
  including darker amber for "to do" on Classic. Lattice text/surface pairs are checked for at least 4.5:1
  contrast, including selected CPUs, machine chips, and tooltips. Item icons and embedded EMI recipes keep
  their original appearance.
- **Every step as a card**: what's ready, in machine, queued and still to do - straight from AE2's own numbers.
- **Efficient tree rendering**: batch graph/background draws and skip off-screen cards, connections and
  item animations, including tall byproduct cards. At far zoom, hide tiny labels and dense dots while
  retaining icons, status colours and full hovers. Text visibility accounts for Minecraft's GUI scale.
  Disable `view.simplifyZoomedOut` in the client config to keep labels and dots at every zoom.
- **CPU storage warnings**: AE2's `Can't Store Contents!` state takes priority over the last-job summary
  and completion animation. A job can have ended while the CPU still cannot return its remaining items or
  fluids to ME storage. Open **Grid** to inspect those contents. This uses AE2's existing client sync and
  works with older Lattice servers; it does not change crafting or storage behavior.
- **Used byproducts** appear as extra output rows on the same recipe card when another step uses them
  (or the job requests that output). Each ingredient has its own connection, including chlorine and hydrogen
  from the same recipe. Secondary rows show encoded amounts per craft; the machine and primary-output
  progress remain shared by the recipe. Unused byproducts stay in the full pattern hover. Client update only.
- **Waiting ingredients**: a to-do card without a reported machine shows `Waiting on N ingredients`
  when the next encoded craft lacks inputs in the CPU. This counts distinct ingredient types, including
  fluids; hover for exact shortfalls. In-flight items and stock elsewhere are not ready in this CPU.
  Hold Shift in the hover for counting details and to distinguish an empty server machine list from
  provider entries hidden by the client.
  If the encoded inputs are ready, it says `Machine not reported` instead of guessing why dispatch has
  not happened. Reported machines retain their current-recipe hover. This only needs a client update.
- **Hover a recipe card** to see its encoded pattern's inputs and outputs, including item/fluid icons,
  per-craft quantities, and byproducts. Progress counts share one line; hold **Shift** for diagnostics
  and keyboard shortcuts. Problems and waiting reasons stay visible normally. This only needs a client update.
- **Focus a recipe**: click its card to highlight it and show only that step and its upstream ingredients
  and recipes. Click another visible card to change focus, or the background to show the full tree again.
  Dragging still pans; **Fit** (`F`) frames the visible branch. Focus stays selected during live updates
  and resets when you switch jobs/CPUs. This only needs a client update.
- **Machine chips**: the real machine for each step (with its icon and anvil name), and its real status:
  - The machine running the recipe appears first in the chooser and on the card. The hover and
    click-to-highlight follow it when work switches machines. Faults on other machines remain visible
    in the recipe tooltip and chooser. This only needs a client update.
  - GregTech CEu machines and multiblocks: recipe progress, idle / switched off, and GregTech's own waiting reason
  - Starting with server version 1.0.16, a GregTech chance output can match an estimated pattern.
    For example, a Macerator processing one Wither Rose at a time can match a pattern for 100 roses
    per Withering Powder. Lattice checks the output and the proportions of all consumed ingredients.
    The estimate never guarantees a drop or changes AE2's counts.
  - Shared multiblock hatches/buses: inspect every attached controller, including block-shared EBFs.
    Each controller's active recipe determines its association; sharing a hatch does not duplicate the
    recipe's outstanding count. This needs a server update and works with older Lattice clients.
  - Furnaces, blast furnaces, smokers: cooking progress, no fuel, output full
  - AE2 Molecular Assemblers: crafting progress, no power
  - When a pattern provider directly touches several machines of the same recipe type, a to-do step
    can show them even while they run other recipes. Click `+N` to inspect the other possible destinations.
    Once the step has work in flight, only confirmed machines from that group stay listed. Starting
    with server version 1.0.17, Lattice observes which face AE2 picked when sending ingredients. If the
    selected machine is still processing another recipe, the step shows as queued. Clients on 1.0.17
    show a busy machine's percentage even before this CPU sends its own ingredients.
  - Subnet setups (pattern provider → ME interface → storage bus → machine) are followed to the real machine.
    A fully resolved route to one controller shows its destination before the recipe starts, including
    a dedicated EBF subnet with several input buses/hatches. Multiple destinations still need recipe evidence.
  - GregTech ME Stocking Input Buses and Hatches can pull from that subnet or from a Storage Bus
    facing another interface on it. Lattice checks the controllers' running recipes and revisits active
    routes as toggle buses switch. Ingredients buffered in MegaCells ME Cell Docks can count toward
    outstanding work before an EBF starts. Only a matching recipe confirms a stocking controller.
    This needs Lattice 1.0.11 or later on the server. Version 1.0.17 also remembers recent stocking
    pulls through a watched interface subnet for five seconds, covering turns between scans.
  - MAE2 Pattern/Item/Fluid Multi-P2P and ordinary item/fluid or MAE2 Pattern P2P routes are followed through
    their connected outputs to the real machines/controllers. Shared outputs still require a recipe match;
    unrelated machines are excluded. This routing fix needs a server update and works with older Lattice clients.
- **Hover a machine** to see its status and the recipe it's running (drawn by EMI if installed).
  Hold **Shift** to add slots, tanks, coordinates, distance and dimension.
  Recipe progress animations in Lattice's hover follow the hovered machine's latest server-reported
  progress, including pauses and actual overclocked durations. EMI, LDLib, and ModularUI progress widgets
  are supported; ordinary recipe browsing keeps its demonstration animations. Missing progress does not
  animate. This only needs a client update and works with existing Lattice servers.
- **Click a machine** to highlight it in the world (through walls).
- **Find distant highlights** with a gold beacon for machines or a pink one for pattern providers.
  The beacon appears beyond 48 blocks, even past terrain render distance. Follow the beam to the
  diamond marking the target. Move within 48 blocks and only the outline remains. Both expire
  together. Beacons appear only in the target's dimension.
- **Find pattern providers** in the crafting tree with Lattice 1.0.18 or later on both sides.
  Hover a recipe and press `P` to outline all providers for its exact pattern in pink, even before
  dispatch or when the machine is unknown. Hold Shift to keep the screen open.
  - Right-click a recipe and choose **Pattern providers** to inspect names, cable faces,
    coordinates, distances and dimensions. Click a row to highlight one provider.
  - Choose **Providers** in the header and **Highlight all** for every tracked recipe in the selected
    CPU job. Shared providers appear once. The list includes current pattern locations, so several
    providers can appear even if only one handled the craft. Raw materials have no recipe of their own.
  - The server looks up locations only on request. Results show up to 1,024 locations and warn when
    incomplete. Use **Refresh** after moving a pattern. Existing machine counts stay separate.
- **Choose a machine**: click a chip's `+N`, or right-click any machine chip, to inspect the associated
  machines and highlight a specific one. Shift-click keeps the screen open. Shift-hover shows distance and
  dimension; distances are only calculated within the same dimension. Pattern providers are excluded
  from machine lists and counts, including entries received from older servers. The client keeps the
  original snapshot for explaining missing destinations; it cannot restore machine data absent from it.
- **Ingredient shortcuts**: hover a recipe card, raw-resource row, or connection and press `R` for EMI
  recipes or `U` for uses. Hovering a connection shows its exact per-craft amount and remaining dispatch
  requirement at normal UI size, independent of graph zoom. EMI remains optional.
- **Copy a pattern**: right-click a recipe card and choose **Copy pattern**, or press `Ctrl+C` while
  hovering it. The clipboard includes exact item/fluid inputs, outputs, quantities and byproducts per craft,
  with Minecraft colour/style codes removed. Copied raw-resource totals also use plain text.
- **Raw resources**: **Raw** in the header expands the full requested job amount from scratch; a recipe's
  right-click menu expands one run of that exact pattern. Stored intermediates are still looked up in the
  network's encoded patterns. A resource is raw only when there is no pattern that can produce more of it
  than it consumes. Calculations use encoded batch sizes, reuse available byproducts, account for explicitly
  returned tools and show surplus separately. They describe one encoded route, not a minimum-cost optimiser:
  alternate patterns/substitutable inputs can change totals, and returned containers may allow cheaper
  staged crafting than a whole batch. Known job patterns are preferred; other intermediates use a resolvable
  network pattern and the encoded ingredient. Unresolvable loops or calculation limits show an explanation
  instead of incomplete totals. The result can be scrolled, refreshed and copied.
- **Suspend / Resume** stops or restarts new ingredient dispatches for the selected job. Machines already
  running finish normally and the CPU continues accepting their outputs. Suspension persists with Lattice's
  tracking data; new jobs start unsuspended.
- The chooser, clipboard, distance, connection tooltips and EMI shortcuts need only a client update.
  **Raw resources and Suspend/Resume need the optional server update too**. They use separate capability
  channels; older clients/servers can still join independently, with protocol 9 unchanged. On older servers
  Raw explains that the capability is unavailable, and Suspend/Resume is hidden.
- **Problems in red** only when a machine itself reports one - nothing is estimated.
- **Shared machines and CPUs handled correctly**: only the step/CPU actually being served shows as working.
  Shared-subnet destinations count toward a recipe's machine list only after their running recipe matches
  its consumed inputs and primary output, including fluid inputs and batch ratios. Unconfirmed destinations
  stay hidden; confirmed machines remain associated while idle or busy with another recipe. The server can
  reuse an association observed by another active CPU on the same network, but only for the same encoded
  pattern and a destination already present in the viewed pattern's routes. It does not copy another job's
  counts or current-work attribution. Busy machines retain their actual recipe hover.
  The `+N` label counts additional associated machines, not every storage-bus destination on the subnet.
  This correction requires updating the server and also works with older Lattice clients.
- **Item animations** along the lines when AE2 sends ingredients to a machine.
- **Job finished**: a short celebration and a summary (time, steps, machines used).
- AE2-style CPU list with the same tooltips.

![Machine panel](docs/machine-panel.png)

## Browser monitor

Install Lattice **1.0.15** on the **client**. Open a crafting CPU or AE2's Crafting Status
and click **Web** in Tree or Grid. Your browser opens a private link on the same computer.
**Ctrl-click Web** to copy the link instead. **Shift-click Web** stops the monitor and invalidates the link.

![Browser monitor showing an example crafting job](docs/web.png)

**With 1.0.15 on both sides**, click **Web** in a terminal's Crafting Status screen, then close the
screen and carry on playing. Click a row in **Crafting CPUs** to change the monitored job. In a
narrow window, click **CPUs** to open the panel. Browser selection is independent of the in-game
selection. Opening **Web** directly on a crafting CPU follows just that CPU.

The server checks the open menu when you start monitoring. Only CPUs from that menu on the same
network can be viewed. Click **Web** again to refresh the CPU list or monitor another network.
Updates pause when the browser stops polling. After two minutes without requests, reopen **Web**
to start a new session. Leaving the world stops the listener. In singleplayer, keep the game unpaused.

**On older servers**, keep the crafting screen open. The browser mirrors the screen and selecting
a CPU in the browser also selects it in Minecraft. Closing the screen clears the browser.

- Background monitoring and **Tree** on a Lattice server show recipes, machine status, reported
  progress and ingredients missing for the next craft.
- The tree and table follow the same primary machine as the in-game card. Select a step to see
  other machines and any faults they report, even when the primary is running normally.
- When mirroring **Grid**, or on a server without Lattice, the browser shows AE2's item and fluid counts.
  The tree and machine details require the data sent by Lattice. A modified AE2 build that changes
  the grid's internal status field may only expose CPU summaries in this mode.
- Drag to pan, scroll to zoom, and press **F** to fit. Select a card to highlight its inputs and see
  details. Click the background or press **Esc** to clear the selection. Use **Grid** for a table,
  click a status along the bottom to filter, or search by item or machine and press **Enter** to
  step through matches.
- The browser starts in the client's colour theme. Press **T** in the browser to cycle Classic,
  Dracula and Nord, or **G** to switch between the tree and table. Browser shortcuts only change
  the local page.
- The client sends small previews of loaded item, fluid and machine sprites. Animated textures
  show a single frame. Custom 3D models can show a flat texture or just their name.

The monitor starts on demand and cannot submit, cancel, suspend or resume crafts.
It listens only on `127.0.0.1` and serves the page
locally. Keep the link private. It can show crafting data, including machine names and
locations, for the current session. If port `8765` is busy, set `web.port` to `0` for an automatically
assigned port in `config/ae2lattice-client.toml`, then restart the client.

## Crafting controls and tracking

Lattice observes AE2 and reads machine state. Resource breakdowns never submit crafts or extract items.
**Cancel** uses AE2's own cancellation; **Suspend/Resume** gates new dispatches without modifying AE2's
tasks, item inventory, or return accounting. It saves its own recipe tracking and suspension metadata
alongside the crafting CPU's saved data. Older Lattice builds ignore the suspension field and resume normal
dispatching when loading that world.

Recipe cards count outstanding outputs separately for each pattern. AE2 does not identify which recipe or
machine returned an item, so identical outputs are credited to the earliest outstanding dispatch for that
item. These counts describe outstanding work, not proof of which physical machine finished first.
If a job was already running before this tracking was installed, missing recipe history is shown as
**unknown** until those untracked outputs return; item-only nodes still show AE2's combined item totals.
The server and clients can be updated independently. Updating both gives the corrected counts in both
cards and tooltips. Clients without Lattice can still join.

## Requirements

- Minecraft **1.20.1**, Forge **47.1+**
- Applied Energistics 2 **15.2+** (tested with 15.4.12 and Star Technology's AE2 build)
- Optional: EMI (recipe box in the machine panel, hides its panel while the tree is open), GregTech CEu Modern

## Install

Put the JAR in the `mods` folder on each side where you want Lattice. Installation is optional on both sides.

- Clients with Lattice can use the tree view and receive live crafting and machine data from the server.
- Clients without Lattice can join normally and use AE2's standard crafting status screen.
- A client with Lattice can join a server without it and use the browser's AE2 item table.
  The tree view needs Lattice on the server to receive data.

Version `1.0.19` and earlier builds from this fork (including client-fix, count-fix, themes and progress-sync)
share the same base protocol (9). A newer server accepts older clients, and a newer client accepts older
servers. Features are enabled only when supported by the other side. Older clients retain their own
tooltip/status behaviour and receive the legacy combined item total when per-recipe history is unknown.
Newer clients show **unknown** instead. Per-recipe counts with known history work on older clients too.
Unrelated upstream builds using a different wire protocol are not covered by this compatibility guarantee.

In singleplayer, just install it on the client. AE2 and the modpack's other required mods are still needed
as usual.

## Config

- `config/ae2lattice-client.toml`: theme (`view.theme`: `CLASSIC`, `DRACULA`, `NORD`), default view,
  animations, celebration (+ sound), and `view.simplifyZoomedOut` (default `true`).
  Under `[highlight]`, `seconds` sets the duration (default `15`) and `beaconDistance` sets the
  threshold in blocks (default `48`). Set `beaconDistance = 0` to keep only the outlines.
  Also includes `updates.notifyOnJoin` (default `true`) for client update notices and `web.port`
  (default `8765`) for the optional browser monitor.
  These settings only require updating the client; existing configs default to Classic.
- `<world>/serverconfig/ae2lattice-server.toml`: how often open tree views are updated
- `config/ae2lattice-updates.toml`: optional automatic updates for this local installation (client or server).

## Optional automatic updates

Disabled by default. To enable, edit `config/ae2lattice-updates.toml` and restart:

```toml
[updates]
enabled = true
```

Lattice checks [this fork's GitHub releases](https://github.com/PolyAnthi/ae2-lattice/releases) at startup and
every two hours in the background, with a final check at shutdown limited to 20 seconds. It downloads only
newer published stable releases with the exact
`ae2lattice-1.20.1-VERSION.jar` asset, a GitHub SHA-256 digest and this fork's Forge/protocol-9 compatibility
manifest. The release and compiled JAR must exist: ordinary branch pushes and source archives are not
updates. The Release workflow builds and publishes the asset; builds from 1.0.4 onward
include the required manifest. Clients and servers enable this setting independently.

Verified updates are staged under `mods/.lattice-updates`. On Linux, Lattice checks both hashes again,
keeps and verifies a `.bak` of the old JAR there, and atomically replaces the installed file while running.
Forge continues reading its already-open old archive; the new version activates on the next launch.
This works with Pterodactyl/container shutdowns because no helper needs to survive the server process.
Replacement never truncates or deletes the installed JAR first. Later checks use the version/hash now on
disk, so they can install subsequent releases without overwriting a manual replacement.

On other platforms, a helper waits for the game/server JVM to exit before performing the same verified
backup and atomic replacement, allowing Windows' loaded-JAR locks to clear. Allow this helper to finish
before restarting. The installed filename stays the same, even if it contains an older version number.
No forced shutdown or automatic restart occurs. Offline/rate-limited checks, invalid downloads or unsafe
replacement conditions leave the installed JAR untouched. Check the game log and the timestamped
`mods/.lattice-updates/updater.log` for download, install and failure messages. An installation failure
retains the verified download for a retry on the next check in that session.

Servers on older builds need a one-time manual upgrade to 1.0.8 or later to get the Linux installer fix.

To roll back with the game/server stopped, replace the Lattice JAR with the desired `.bak` file and disable
automatic updates. Other mods and world data are never replaced by the updater.

## Client update notices

When joining a multiplayer server, the client checks for a newer compatible published release and shows
`[Lattice] Update available: CURRENT → NEW. [Download]` in chat. Click Download to open this fork's releases.
If the server is outdated, a separate notice shows its installed version too:
`[Lattice] Server Lattice is outdated: SERVER_VERSION → LATEST. [Download]`
This works even when your client is current. The server version comes from Forge's existing login
metadata, so older Lattice servers need no update. Missing or unrecognized versions produce no server notice.

Checks run in the background and share a two-hour cache, including failures. Client notices appear once
per newer version per game launch; server notices appear once per server address/installed version/release.
Offline checks are silent. Singleplayer does not trigger a join notice.

Both notices compare against published releases. They never force an update or enable auto-install. To disable notices,
set `updates.notifyOnJoin = false` in `config/ae2lattice-client.toml`. Disable both this setting and automatic
updates to stop Lattice's GitHub update checks entirely.

## Publishing releases from this fork

The workflows publish to **GitHub Releases only**, using the built-in `GITHUB_TOKEN`. No personal token,
Modrinth token or CurseForge token is needed. The upstream publishing destinations have been removed.

1. Enable GitHub Actions in `PolyAnthi/ae2-lattice` if the fork's Actions page prompts you to do so.
   Commit and push these workflows and the accompanying code. Put them on the default branch (`main`)
   to make the manual **Run workflow** button available.
2. Set a fresh patch `mod_version` in `gradle.properties` and add its `## VERSION` section at the top of
   `CHANGELOG.md`. Commit and push. This build is `1.0.19`. The next delivered fix should be `1.0.20`.
3. Push or merge the release commit to **main**. **Release** automatically builds/tests it and publishes
   its version if it has not already been published. It creates the matching `vVERSION` tag at that commit.
   Later main pushes with the same version still build/test, then skip publication successfully.
   For the next release, bump `mod_version`, add the changelog entry and push to main again.

You can also use **Actions → Release → Run workflow** and select a release branch, or tag the intended
commit yourself and push that tag:

```sh
git tag -a v1.0.19 -m "Lattice 1.0.19"
git push origin v1.0.19
```

All paths run the same Windows/Linux builds and tests, validate the packaged version and compatibility
manifest, then publish the tested Linux-built JAR (also usable on Windows) and its `.sha256` file. Release
notes come from that version's changelog section. A tag must match `mod_version`; when publishing a new
release, an existing tag must point to the selected commit. Published releases are skipped and never
overwritten: use a new patch version for a new JAR.
An interrupted draft upload can be retried by rerunning the failed publish job.

After **Release** succeeds, the JAR appears under [Releases](https://github.com/PolyAnthi/ae2-lattice/releases).
Opted-in 1.0.4+ installations discover it on their next check; 1.0.5+ clients can also show the join notice.
Older installations need a manual update once to gain these features. Ordinary **Build and test** runs
provide test reports and downloadable Actions artifacts for testing, but do not publish an update.

GitHub's [manual workflow instructions](https://docs.github.com/en/actions/how-tos/manage-workflow-runs/manually-run-a-workflow)
explain the default-branch requirement. If publishing is blocked by repository/organization policy, allow
the Release job its declared `contents: write` permission; no additional secret is required.

## Building

```
./gradlew build
```

## License

MIT - see [LICENSE](LICENSE).

The browser uses [Who Ths Font by Artem Repnikov](https://github.com/WhoThsGuy/who-ths-font/releases/tag/v1.11)
under the [SIL Open Font License 1.1](src/main/resources/ae2lattice-web/OFL.txt).
