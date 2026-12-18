// Offline administrator tool. Stop the server before applying a reassignment.
package unciv.fs.local;

import com.unciv.logic.civilization.Civilization;
import com.unciv.logic.civilization.PlayerType;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Reassign an existing major civilization without advancing or restarting the game. */
public final class FsReassignCiv {
    private FsReassignCiv() {}
    public static void main(String[] args) { System.exit(run(args)); }

    public static int run(String[] args) {
        Path temporaryResources = null;
        try {
            Map<String,String> values = new HashMap<>();
            Set<String> flags = new HashSet<>();
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                if (Set.of("--apply", "--replace-human", "--list", "--help").contains(arg)) flags.add(arg);
                else if (Set.of("--save", "--civ", "--player-id").contains(arg) && i + 1 < args.length)
                    values.put(arg, args[++i]);
                else throw new IllegalArgumentException("Unknown or incomplete argument: " + arg);
            }
            if (flags.contains("--help") || args.length == 0) {
                System.out.println("Stop the server before --apply. Omit --apply for a preview.");
                System.out.println("java -cp server.jar unciv.fs.local.FsReassignCiv --save Saves/GAME_ID.json --list");
                System.out.println("java -cp server.jar unciv.fs.local.FsReassignCiv --save Saves/GAME_ID.json --civ France --player-id UUID [--apply] [--replace-human]");
                return 0;
            }
            Path save = Path.of(required(values,"--save")).toRealPath();
            if (!Files.isRegularFile(save) || !save.getFileName().toString().endsWith(".json"))
                throw new IllegalArgumentException("Use the server's GAME_ID.json save file.");
            String playerId = flags.contains("--list") ? null : required(values,"--player-id");
            if (playerId != null && !UUID.fromString(playerId).toString().equals(playerId))
                throw new IllegalArgumentException("Player ID must be a canonical lowercase UUID.");
            if (FsBootstrap.vanillaRuleset == null) {
                Path jar = Path.of(FsReassignCiv.class.getProtectionDomain().getCodeSource().getLocation().toURI());
                temporaryResources = Files.createTempDirectory("unciv-takeover-").toRealPath();
                if (!FsBootstrap.init(jar.toFile(), temporaryResources.resolve("resources").toFile(),
                                      temporaryResources.resolve("Saves").toFile()))
                    throw new IllegalStateException("Could not initialize game rules from the standalone server JAR.");
            }
            FsGameState state = new FsGameState();
            if (!state.loadFromFile(save.toFile())) throw new IllegalArgumentException("Could not load save.");
            if (flags.contains("--list")) {
                for (Civilization civ : state.gameInfo.getCivilizations())
                    if (civ.isMajorCiv() && !civ.isDefeated())
                        System.out.println(civ.getCivName() + "\t" + (civ.isHuman() ? "Human" : "AI"));
                return 0;
            }
            Civilization civ = FsTargeting.findCivByNameOrId(state.gameInfo, required(values,"--civ"));
            if (civ == null || !civ.isMajorCiv() || civ.isDefeated())
                throw new IllegalArgumentException("Choose an existing, undefeated major civilization.");
            String oldPlayerId = civ.getPlayerId();
            for (Civilization other : state.gameInfo.getCivilizations())
                if (other != civ && playerId.equals(other.getPlayerId()))
                    throw new IllegalArgumentException("This player ID already controls another civilization.");
            if (civ.isHuman() && !playerId.equals(oldPlayerId) && !flags.contains("--replace-human"))
                throw new IllegalArgumentException("Replacing a human requires --replace-human and the original player's agreement.");

            String name = save.getFileName().toString();
            Path ownership = save.resolveSibling(name.substring(0,name.length()-5) + ".civs.json");
            if (Files.isSymbolicLink(ownership)) throw new IllegalArgumentException("Ownership file must not be a symlink.");
            Map<String,Object> mappings = Files.exists(ownership)
                ? FsJson.asObject(FsJson.parse(Files.readString(ownership))) : new LinkedHashMap<>();
            for (String key : List.of("civs", "uuids", "uuidPlayers")) {
                Object existing = mappings.get(key);
                if (existing != null && !(existing instanceof Map))
                    throw new IllegalArgumentException("Invalid ownership mapping: " + key);
            }
            Map<String,Object> owners = mapping(mappings,"civs");
            Map<String,Object> uuids = mapping(mappings,"uuids");
            Map<String,Object> uuidPlayers = mapping(mappings,"uuidPlayers");
            Set<String> removedPlayers = new HashSet<>();
            if (oldPlayerId != null && !oldPlayerId.isEmpty()) removedPlayers.add(oldPlayerId);
            removedPlayers.add(playerId);
            owners.entrySet().removeIf(entry -> {
                boolean stale = removedPlayers.contains(entry.getKey()) || matchesCiv(entry.getValue(),civ);
                if (stale) removedPlayers.add(entry.getKey());
                return stale;
            });
            Set<String> removedUuids = new HashSet<>();
            removedUuids.add(playerId); // The new player's UUID may retain an obsolete assignment.
            uuids.forEach((id, owner) -> { if (matchesCiv(owner,civ)) removedUuids.add(id); });
            uuidPlayers.forEach((id, owner) -> { if (removedPlayers.contains(owner)) removedUuids.add(id); });
            for (String id : removedUuids) { uuids.remove(id); uuidPlayers.remove(id); }
            owners.put(playerId,civ.getCivName());
            System.out.println("Reassign " + civ.getCivName() + " to the supplied player ID; turn " + state.gameInfo.getTurns() + ".");
            if (!flags.contains("--apply")) {
                System.out.println("Preview only. Stop the server, then repeat with --apply. No save files changed.");
                return 0;
            }
            civ.setPlayerType(PlayerType.Human);
            civ.setPlayerId(playerId);
            String updated = state.toSaveJson();
            if (updated == null) throw new IllegalStateException("Could not serialize the reassigned game.");
            // Verify the new representation through the same loader clients and the server use.
            var verified = com.unciv.json.UncivJsonKt.json().fromJson(com.unciv.logic.GameInfo.class,updated);
            if (!playerId.equals(verified.getCivilization(civ.getCivName()).getPlayerId()))
                throw new IllegalStateException("Serialized ownership verification failed.");
            writeWithBackups(save,ownership,updated,FsJson.encode(mappings));
            System.out.println("Saved with .bak backups. Restart the server; players must reopen the game.");
            return 0;
        } catch (Exception error) {
            System.err.println("Takeover rejected: " + error.getMessage());
            return 2;
        } finally {
            if (temporaryResources != null) {
                Path root = temporaryResources;
                // Delete only the task-created temporary directory, never a save directory.
                Path tempParent = Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath().normalize();
                if (root.startsWith(tempParent) && root.getFileName().toString().startsWith("unciv-takeover-")) {
                    try (var files = Files.walk(root)) {
                        for (Path file : files.sorted(Comparator.reverseOrder()).toList()) Files.delete(file);
                    } catch (Exception cleanup) { System.err.println("Temporary resources retained: " + root); }
                }
            }
        }
    }
    private static String required(Map<String,String> values, String key) {
        String value = values.get(key);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing " + key);
        return value;
    }
    private static boolean matchesCiv(Object value, Civilization civ) {
        return civ.getCivName().equals(value) || civ.getCivID().equals(value);
    }
    @SuppressWarnings("unchecked")
    private static Map<String,Object> mapping(Map<String,Object> root, String key) {
        return (Map<String,Object>) root.computeIfAbsent(key,k -> new LinkedHashMap<>());
    }
    private static void replace(Path source, Path target) throws Exception {
        try { Files.move(source,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
        catch (AtomicMoveNotSupportedException ignored) { Files.move(source,target,StandardCopyOption.REPLACE_EXISTING); }
    }
    private static void writeWithBackups(Path save, Path ownership, String gameJson, String ownerJson) throws Exception {
        String suffix = ".before-takeover-" + UUID.randomUUID() + ".bak";
        Path saveBackup = save.resolveSibling(save.getFileName() + suffix);
        Path ownerBackup = ownership.resolveSibling(ownership.getFileName() + suffix);
        boolean hadOwnership = Files.exists(ownership);
        Files.copy(save,saveBackup);
        if (hadOwnership) Files.copy(ownership,ownerBackup);
        Path stagedSave = Files.createTempFile(save.getParent(),"takeover-",".tmp");
        Path stagedOwners = Files.createTempFile(save.getParent(),"takeover-",".tmp");
        try {
            Files.writeString(stagedSave,gameJson,StandardCharsets.UTF_8);
            Files.writeString(stagedOwners,ownerJson,StandardCharsets.UTF_8);
            replace(stagedSave,save);
            replace(stagedOwners,ownership);
        } catch (Exception error) {
            Files.copy(saveBackup,save,StandardCopyOption.REPLACE_EXISTING);
            if (hadOwnership) Files.copy(ownerBackup,ownership,StandardCopyOption.REPLACE_EXISTING);
            else Files.deleteIfExists(ownership);
            throw error;
        } finally {
            Files.deleteIfExists(stagedSave); Files.deleteIfExists(stagedOwners);
        }
    }
}
