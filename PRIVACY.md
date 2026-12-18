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

Verify Character requests public raid kill counts from the RuneScape hiscores
and synchronized Collection Log information from TempleOSRS for the logged-in
RSN. The plugin does not send bank, inventory, equipment, boat, or POH contents
to those services.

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
