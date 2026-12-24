# Privacy

ClanHQ does not contain a ClanHQ server address, installation token, Discord
credential, or RuneScape credential. Connection settings are blank by default.

## Local collection

Character snapshots are collected only after the player clicks Character Sync or
Bingo Character Submit. Those actions read the complete available bank,
inventory, and equipped-item contents. Evidence remains in memory until the
request completes or RuneLite closes. Before capture, RuneLite shows the
configured destination and data categories and requires confirmation.

## External requests

Character Sync sends the RSN, levels, capture timestamp, submission ID, and
complete bank, inventory, and equipment contents to the configured ClanHQ
server. Promotion requirements are not present in or evaluated by RuneLite.

If a player explicitly clicks Bingo Character Submit, the plugin sends the RSN,
event code, capture timestamp, submission ID, levels, and complete bank,
inventory, and equipment contents (item IDs, names, and quantities) to the
configured ClanHQ server. ClanHQ retains the original snapshot for audit and an
additions-only verified-item history for the linked Discord identity.

Players should configure only a destination supplied by a clan they trust.
HTTP destinations are rejected except for localhost development.

Pairing sends a short-lived Discord-generated code, a user-visible device
label, and a locally generated random installation token to the configured
ClanHQ server. The code is consumed once. ClanHQ stores only a one-way hash of
the installation token; RuneLite retains the token in a secret configuration
field. Daily-task requests identify the linked Discord wallet through that
token and do not send bank contents.

The Overview module can disconnect the current device. ClanHQ revokes the
server-side token before RuneLite removes the local pairing. ClanHQ also
automatically revokes all installations after the linked Discord identity no
longer owns an active clan member.

Bingo screenshots are off by default. If you enable them, the plugin can
send the full game frame to ClanHQ with your drop. The image includes any
visible chat, including private messages, and can appear in the configured
Discord channel. A banner below the frame identifies the event, drop, RSN,
team when available, and UTC time. The plugin creates the image in memory
and does not save it to disk. Turning on the live overlay alone does not
enable screenshot uploads.

Bingo Activity requests recent drops for the active event from the paired
ClanHQ server. Other eligible viewers can see the submitted item, RSN, team,
quantity, and time when available. Credits recorded on the board show the
team and tile. The activity feed contains no screenshots or Discord review links.

## Optional solo bingo progress

**Share solo bingo progress** is off by default. It applies to active
gear-restricted solo events you join while Bingo is enabled. The plugin checks
the registered character’s worn items and inventory when they change, each
game tick, at combat start and when it detects progress. Locked or unreadable worn gear pauses solo
credit. Returning to allowed gear starts a fresh XP baseline. The plugin
remembers equipment worn during combat so changing gear before the kill
cannot restore credit for a disqualified fight or its matching loot.

For a solo event the plugin checks your backpack locally against your
character’s list of locked combat items. The first backpack match appears in
your own game chat. A local overlay lists all blocking items, grouped by
equipment and inventory. Bank them before combat. A blocked item or
unreadable inventory during combat invalidates that fight even if you
remove the item. Carrying a locked item alone does not pause skill XP.

When you submit an eligible gear drop, **Unlock pending** lets you carry
or equip that item for up to 30 seconds from the drop. The plugin keeps
dependent reports and any enabled screenshots in memory until ClanHQ
confirms the item on your character’s gear list. If you wore the item,
XP updates also wait. A rejection, timeout or tracking reset discards
unconfirmed credit. Picking up a previously owned item cannot start an unlock.

When tracking starts or resumes, credit stays paused until ten consecutive
game ticks out of combat with allowed gear. The plugin checks nearby NPCs
locally for existing combat and visible injuries. It starts a new XP baseline
after this check. XP gained during the gap does not count.

With sharing enabled, your paired ClanHQ server receives your RSN, event ID,
submission ID, timestamp and currently worn item IDs with eligible reports.
Drop, boss and activity reports also include the item IDs worn during
the encounter and a count of ten clean starting ticks. Boss and drop
reports confirm that the inventory check passed. Backpack contents, nearby NPC lists,
health and targeting data stay on your device. Boss and activity reports
include the target key, quantity
and, where applicable, the completion count and raid mode. The plugin
reads game messages locally and sends no chat text in these progress reports.
XP reports include a random session ID, absolute skill totals at the start
of tracking and then the totals for changed skills. The solo trial stores
reports and personal unlocks against your registration to check claims and
prevent duplicate credit.

For joined solo events with Drip Bank, the bank overlay reads visible item
slots and quantities locally to show which items are eligible. It never
sends a full bank or backpack listing. The plugin compares carried items
and equipment between ticks and checks interactions, game messages,
activity interfaces and point counters locally. It sends changes to tracked
materials and coins, purchases, gear drops, point gains, unlock choices and
the relevant activity or skill. Reports include the event, RSN, time,
submission ID and worn equipment. These checks run in either bank view.
ClanHQ stores personal allowances and unlocks. Organizers can see uncertain
gains by RSN, item, amount, reason and time and approve or deny them.

Screenshots and playtime have separate settings. Turning off solo sharing
stops new reports and leaves previously submitted records on the server.

## Pausing Bingo

**Pause tracking** saves your choice in your RuneLite profile. It suspends
new personal Bingo reports without changing sharing preferences. The board
and shared activity can still refresh. Reports already sent and playtime
earned before the pause can finish syncing. Resuming starts a fresh session.

## Optional Bingo playtime

**Share bingo playtime** is off by default. With both Bingo and sharing
enabled, the plugin uses RuneLite's elapsed time since mouse or keyboard
input to estimate idle time for your eligible logged-in character during
an active Bingo. It does not read what you type or record mouse positions.

About every 30 seconds and when a session ends, the plugin sends the event
ID, RSN, batch start time and counts of active and idle seconds to your
paired ClanHQ server. It uses the existing installation credential. ClanHQ
stores totals per event and character with the linked Discord user ID and
the last batch end time to prevent double counting. Participants can view
RSNs and totals during the event. Event managers can retrieve them during
and after the event and post a team table visible to everyone who can read
the Discord channel. Playtime sharing does not send screenshots or item data.

The setting applies to future eligible events until switched off. Turning
it off stops collection and discards pending time on this device. Previously
received totals remain on the server.
