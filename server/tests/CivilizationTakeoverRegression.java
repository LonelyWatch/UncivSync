import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import java.io.ByteArrayOutputStream;
import unciv.fs.local.*;

/** Offline takeover uses private fixture copies; never edits the input save. */
public class CivilizationTakeoverRegression {
    static final String NEW_PLAYER = "11111111-2222-4333-8444-555555555555";
    static Path root, fixture, jar;
    static int passed, failed;
    interface Case { void run() throws Exception; }
    static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static void test(String name, Case body) {
        try { body.run(); passed++; System.out.println("PASS " + name); }
        catch (Throwable error) { failed++; System.out.println("FAIL " + name + ": " + error); }
    }
    static Path fresh(String name) throws Exception {
        Path dir = Files.createDirectory(root.resolve(name));
        Path save = dir.resolve("game.json");
        Files.copy(fixture, save);
        return save;
    }
    static FsGameState load(Path save) {
        FsGameState state = new FsGameState();
        check(state.loadFromFile(save.toFile()), "save failed to load");
        return state;
    }
    static int run(Path save, String civ, String pid, String... options) {
        ArrayList<String> args = new ArrayList<>(List.of("--save", save.toString(), "--civ", civ, "--player-id", pid));
        args.addAll(List.of(options));
        return FsReassignCiv.run(args.toArray(String[]::new));
    }
    public static void main(String[] args) throws Exception {
        jar = Path.of(args[0]); root = Path.of(args[1]); fixture = Path.of(args[2]);
        check(FsBootstrap.init(jar.toFile(), root.resolve("resources").toFile(), root.toFile()), "bootstrap failed");
        test("takeover preview writes nothing", () -> {
            Path save = fresh("preview"); byte[] before = Files.readAllBytes(save);
            check(run(save,"France",NEW_PLAYER) == 0, "preview failed");
            check(Arrays.equals(before,Files.readAllBytes(save)), "preview changed save");
            try (var files = Files.list(save.getParent())) { check(files.count() == 1, "preview created extra files"); }
        });
        test("AI takeover survives reload and keeps turn, cities and other owners", () -> {
            Path save = fresh("ai"); FsGameState before = load(save);
            String otherPid = before.gameInfo.getCivilization("Rome").getPlayerId();
            Path sidecar = save.resolveSibling("game.civs.json");
            String old = FsJson.encode(Map.of("civs",Map.of("obsolete","France",otherPid,"Rome"),
                "uuids",Map.of("old-uuid","France","rome-uuid","Rome",NEW_PLAYER,"obsolete-civ"),
                "uuidPlayers",Map.of("old-uuid","obsolete","rome-uuid",otherPid)));
            Files.writeString(sidecar,old);
            byte[] original = Files.readAllBytes(save);
            check(run(save,"France",NEW_PLAYER,"--apply") == 0, "takeover rejected");
            FsGameState after = load(save);
            var civ = FsTargeting.findCivByPlayerId(after.gameInfo,NEW_PLAYER);
            check(civ != null && civ.isHuman() && civ.getCivName().equals("France"), "new player cannot control France");
            check(after.gameInfo.getTurns() == before.gameInfo.getTurns(), "turn changed");
            check(civ.getCities().size() == before.gameInfo.getCivilization("France").getCities().size(), "cities lost");
            check(after.gameInfo.getCivilization("Rome").getPlayerId().equals(otherPid), "other player changed");
            var mappings = FsJson.asObject(FsJson.parse(Files.readString(sidecar)));
            check("France".equals(FsJson.asObject(mappings.get("civs")).get(NEW_PLAYER)), "new mapping missing");
            check(!FsJson.asObject(mappings.get("uuids")).containsKey("old-uuid"), "old UUID can reclaim civ");
            check(!FsJson.asObject(mappings.get("uuids")).containsKey(NEW_PLAYER), "new player's stale UUID still overrides its new civ");
            check("Rome".equals(FsJson.asObject(mappings.get("uuids")).get("rome-uuid")), "other UUID removed");
            try (var files = Files.list(save.getParent())) {
                check(files.filter(p -> p.toString().endsWith(".bak")).anyMatch(p -> {
                    try { return Arrays.equals(original,Files.readAllBytes(p)); } catch(Exception e) { return false; }
                }), "exact save backup missing");
            }
            FsServer server = new FsServer(0,save.getParent().toFile());
            FsRoom room = new FsRoom(after.gameInfo.getGameId(),server); room.gameState = after;
            FsSession session = new FsSession(new CityConquestRegression.OfflineSocket(),server);
            session.room = room; session.playerId = NEW_PLAYER; session.playerUUID = NEW_PLAYER;
            var city = civ.getCities().get(0);
            var result = FsOpPipeline.process(room,session,"city.rename",
                Map.of("cityId",city.getId(),"civ","France","name","Takeover check"));
            check(result.applied && city.getName().equals("Takeover check"), "new player cannot operate the city: " + result.reason);
        });
        test("human replacement requires explicit option", () -> {
            Path save = fresh("human"); byte[] original = Files.readAllBytes(save);
            check(run(save,"Germany",NEW_PLAYER,"--apply") != 0, "silently replaced human");
            check(Arrays.equals(original,Files.readAllBytes(save)), "rejected operation wrote save");
            check(run(save,"Germany",NEW_PLAYER,"--apply","--replace-human") == 0, "replacement failed");
            check(load(save).gameInfo.getCivilization("Germany").getPlayerId().equals(NEW_PLAYER), "replacement not persisted");
        });
        test("duplicate player ID is rejected", () -> {
            Path save = fresh("duplicate"); String pid = load(save).gameInfo.getCivilization("Rome").getPlayerId();
            check(run(save,"France",pid,"--apply") != 0, "player assigned two civilizations");
        });
        test("city states cannot be taken over", () -> {
            Path save = fresh("minor"); check(run(save,"Bratislava",NEW_PLAYER,"--apply") != 0,"accepted city state");
        });
        test("malformed ownership file leaves save untouched", () -> {
            Path save = fresh("malformed"); byte[] original = Files.readAllBytes(save);
            Files.writeString(save.resolveSibling("game.civs.json"),"{broken");
            check(run(save,"France",NEW_PLAYER,"--apply") != 0,"accepted broken sidecar");
            check(Arrays.equals(original,Files.readAllBytes(save)),"save changed before sidecar validated");
        });
        test("compressed multiplayer save is accepted", () -> {
            Path save = fresh("compressed"); ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (GZIPOutputStream gzip = new GZIPOutputStream(bytes)) { gzip.write(Files.readAllBytes(save)); }
            Files.writeString(save,Base64.getEncoder().encodeToString(bytes.toByteArray()));
            check(run(save,"France",NEW_PLAYER,"--apply") == 0,"compressed input rejected");
            check(load(save).gameInfo.getCivilization("France").isHuman(),"compressed save not reassigned");
        });
        test("invalid player UUID is rejected", () -> {
            Path save = fresh("bad-id"); check(run(save,"France","not-a-player-id","--apply") != 0,"bad ID accepted");
        });
        System.out.println("RESULT passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }
}
