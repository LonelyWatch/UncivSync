# City conquest regressions

These checks exercise the real authoritative operation pipeline and the client's
incremental city merger without opening a listener or starting the game UI.
Use JDK 21+ and Python 3.10+ after building the paired desktop core and standalone server:

```sh
python server/tests/run-regressions.py server/build/server.jar /private/path/turn155.decoded.json
```

The fixture is an unpublished turn-155 save from the original report: Germany's
Swordsman 359 at (20,-4), adjacent to Philadelphia at (20,-5), city ID
`4168c64e-bd18-4d2b-9b71-cc29b0872185`. Supply that fixture locally; an arbitrary
save will not reproduce this setup. Tests load a fresh copy for each case and
reduce the city's health only in memory. The input save is never rewritten.
Generated resources and saves stay in a temporary directory under `server/build/`.

Expected: 15 conquest, 4 client visibility, 8 offline takeover, 12 spectator and 9 repeated-conquest checks pass.
Repeated-conquest checks use Washington's actual original-capital state: Germany
captures and puppets it, America recaptures and automatically annexes it, then
Germany captures it again and chooses puppet or annex. They invoke the real
client alert merger and full-state filter, and verify immediate ownership/sight.
A headless screen fixture invokes the actual popup choice handler to check routing
when current-player metadata differs from the viewer, without creating a GL stage.
Spectator checks cover legacy role inference, participant/readiness projections,
reconnect cleanup, read-only actions, turn advancement with no observer acknowledgement,
successive pushed snapshots and client connection/ready-message behavior.
The takeover checks cover previews, AI control, human replacement, duplicate IDs,
city states, invalid sidecars, compressed saves and invalid UUIDs. They use copies
of the fixture and verify exact backups and removal of obsolete UUID assignments.
The client checks verify
immediate owner/territory/visibility consistency on annexation, puppeting and
liberation, without advancing a turn or replacing the GameInfo object. These
checks do not substitute for a Windows/Android multiplayer playtest.
