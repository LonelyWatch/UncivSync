import java.io.*;
import java.util.*;
import com.unciv.logic.GameInfo;
import com.unciv.logic.city.City;
import com.unciv.logic.civilization.*;
import com.unciv.logic.map.mapunit.MapUnit;
import unciv.fs.local.*;

/** Real operation-pipeline regression tests; no listener or network connection is started. */
public class CityConquestRegression {
    static File root, save;
    static int passed, failed;
    interface Case { void run() throws Exception; }
    static class OfflineSocket extends java.net.Socket {
        public InputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
        public OutputStream getOutputStream() { return new ByteArrayOutputStream(); }
    }
    static class Context {
        GameInfo game;
        Civilization germany;
        City city;
        FsRoom room;
        FsSession session;
        Context(GameInfo game) throws Exception {
            this.game = game;
            germany = game.getCivilizations().stream().filter(c -> c.getCivName().equals("Germany")).findFirst().orElseThrow();
            city = FsTargeting.findCityById(game, "4168c64e-bd18-4d2b-9b71-cc29b0872185");
            FsServer server = new FsServer(0, new File(root, "Saves"));
            room = new FsRoom(game.getGameId(), server);
            room.gameState = new FsGameState(); room.gameState.gameInfo = game;
            session = new FsSession(new OfflineSocket(), server);
            session.room = room; session.playerId = germany.getPlayerId(); session.playerUUID = session.playerId;
            FsOpHandler.refreshAllVision(game);
        }
        FsOpPipeline.Outcome op(String name, Map<String,Object> data) {
            return FsOpPipeline.process(room, session, name, data);
        }
        FsOpPipeline.Outcome choose(String choice) {
            return op("civ.cityConquerChoice", new LinkedHashMap<>(Map.of(
                "cityId", city.getId(), "cityName", city.getName(), "civ", city.getCiv().getCivName(),
                "x", city.getLocation().getX(), "y", city.getLocation().getY(), "choice", choice)));
        }
        boolean pending() {
            return germany.getPopupAlerts().stream().anyMatch(a -> a.getType() == AlertType.CityConquered && a.getValue().equals(city.getId()));
        }
        void conquer() {
            city.setHealth(1);
            FsOpPipeline.Outcome attack = attack(359);
            require(attack.applied, "fixture attack rejected: " + attack.reason);
            require(city.getHasJustBeenConquered() && pending(), "fixture did not enter pending conquest");
            require(city.getCiv().getCivName().equals("America"), "fixture prematurely transferred city");
        }
        FsOpPipeline.Outcome attack(int unitId) {
            MapUnit unit = FsTargeting.findUnitById(game, unitId);
            Map<String,Object> data = new LinkedHashMap<>();
            data.put("unitId", unitId); data.put("civ", "Germany"); data.put("unitType", unit.getName());
            data.put("fromX", unit.getTile().getPosition().getX()); data.put("fromY", unit.getTile().getPosition().getY());
            data.put("fromAttackX", unit.getTile().getPosition().getX()); data.put("fromAttackY", unit.getTile().getPosition().getY());
            data.put("toX", city.getLocation().getX()); data.put("toY", city.getLocation().getY());
            data.put("targetCityId", city.getId());
            return op("unit.attack", data);
        }
        void assertOwned(String name) {
            require(city.getCiv().getCivName().equals(name), "city still belongs to " + city.getCiv().getCivName());
            require(!city.getHasJustBeenConquered(), "temporary conquered flag was not cleared");
            require(!pending(), "completed conquest still has an alert");
        }
    }
    static Context fresh() throws Exception { return new Context(FsBootstrap.loadGame(save)); }
    static void require(boolean yes, String message) { if (!yes) throw new AssertionError(message); }
    static void test(String name, Case body) {
        try { body.run(); passed++; System.out.println("PASS " + name); }
        catch (Throwable failure) { failed++; System.out.println("FAIL " + name + ": " + failure); }
    }
    public static void main(String[] args) throws Exception {
        root = new File(args[1]).getAbsoluteFile(); save = new File(args[2]).getAbsoluteFile();
        require(FsBootstrap.init(new File(args[0]).getAbsoluteFile(), new File(root,"resources"), new File(root,"Saves")), "bootstrap failed");
        test("normal city attack remains legal", () -> {
            Context c = fresh(); int health = c.city.getHealth();
            require(c.attack(359).applied && c.city.getHealth() < health, "normal attack rejected");
        });
        for (String action : List.of("annex", "puppet", "raze")) test("capture then " + action, () -> {
            Context c = fresh(); c.conquer();
            require(c.choose(action).applied, "conquest choice rejected"); c.assertOwned("Germany");
            require(c.city.isPuppet() == action.equals("puppet"), "puppet state does not match choice");
            require(c.city.isBeingRazed() == action.equals("raze"), "raze state does not match choice");
        });
        test("liberation transfers to the founder", () -> {
            Context c = fresh();
            Civilization rome = c.game.getCivilizations().stream().filter(x -> x.getCivName().equals("Rome")).findFirst().orElseThrow();
            c.city.setFoundingCivObject(rome); c.conquer();
            require(c.choose("liberate").applied, "liberation rejected"); c.assertOwned("Rome");
        });
        test("popup dismissal cannot lose a pending conquest", () -> {
            Context c = fresh(); c.conquer();
            c.op("civ.alertSeen", new LinkedHashMap<>(Map.of("type", "CityConquered", "value", c.city.getId())));
            require(c.pending(), "alertSeen erased unresolved conquest");
            require(c.choose("annex").applied, "annex after early dismissal rejected"); c.assertOwned("Germany");
        });
        test("invalid choice retains the pending alert", () -> {
            Context c = fresh(); c.conquer(); c.city.puppetCity(c.germany);
            require(!c.choose("unknown").applied, "invalid choice accepted");
            require(c.pending(), "invalid choice erased the alert");
        });
        test("other players cannot acquire an unclaimed enemy city", () -> {
            Context c = fresh(); int gold = c.germany.getGold();
            require(!c.choose("annex").applied, "uncaptured city was acquired");
            require(c.city.getCiv().getCivName().equals("America") && c.germany.getGold() == gold, "rejected choice changed state");
        });
        test("another player cannot take the conqueror's pending city", () -> {
            Context c = fresh(); c.conquer();
            Civilization rome = c.game.getCivilizations().stream().filter(x -> x.getCivName().equals("Rome")).findFirst().orElseThrow();
            c.session.playerId = rome.getPlayerId(); c.session.playerUUID = c.session.playerId;
            require(!c.choose("annex").applied, "wrong player acquired captured city");
            require(c.city.getCiv().getCivName().equals("America") && c.pending(), "wrong-player choice destroyed pending state");
        });
        test("pending conquest survives a save reload", () -> {
            Context c = fresh(); c.conquer();
            String json = c.room.gameState.toSaveJson();
            GameInfo restored = com.unciv.json.UncivJsonKt.json().fromJson(GameInfo.class, json);
            restored.setRuleset(FsBootstrap.vanillaRuleset); restored.setTransients();
            Context r = new Context(restored);
            require(!r.city.getHasJustBeenConquered() && r.pending(), "fixture did not reproduce transient reset");
            require(r.choose("annex").applied, "pending choice failed after reload"); r.assertOwned("Germany");
        });
        test("duplicate annex does not reconquer an owned city", () -> {
            Context c = fresh(); c.conquer();
            require(c.choose("annex").applied, "initial annex rejected");
            int population = c.city.getPopulation().getPopulation(), gold = c.germany.getGold();
            c.choose("annex");
            require(c.city.getPopulation().getPopulation() == population && c.germany.getGold() == gold, "duplicate annex applied conquest twice");
            c.assertOwned("Germany");
        });
        test("duplicate puppet does not award capture benefits twice", () -> {
            Context c = fresh(); c.conquer();
            require(c.choose("puppet").applied, "initial puppet choice rejected");
            int population = c.city.getPopulation().getPopulation(), gold = c.germany.getGold();
            require(c.choose("puppet").applied, "repeated puppet choice rejected");
            require(c.city.isPuppet() && c.city.getPopulation().getPopulation() == population && c.germany.getGold() == gold,
                "duplicate puppet applied conquest twice");
            c.assertOwned("Germany");
        });
        test("wildcard dismissal cannot erase unresolved conquests", () -> {
            Context c = fresh(); c.conquer();
            c.op("civ.alertSeen", new LinkedHashMap<>(Map.of("type", "CityConquered")));
            require(c.pending(), "wildcard dismissal erased pending conquest");
        });
        test("alerts for vanished cities remain dismissible", () -> {
            Context c = fresh();
            c.germany.getPopupAlerts().add(new PopupAlert(AlertType.CityConquered, "missing-city"));
            require(c.op("civ.alertSeen", new LinkedHashMap<>(Map.of("type", "CityConquered", "value", "missing-city"))).applied,
                "stale alert dismissal rejected");
            require(c.germany.getPopupAlerts().stream().noneMatch(a -> a.getType() == AlertType.CityConquered && a.getValue().equals("missing-city")),
                "stale alert was retained forever");
        });
        test("ordinary alerts remain dismissible", () -> {
            Context c = fresh(); c.germany.getPopupAlerts().add(new PopupAlert(AlertType.WarDeclaration, "Rome"));
            require(c.op("civ.alertSeen", new LinkedHashMap<>(Map.of("type", "WarDeclaration", "value", "Rome"))).applied, "normal alert dismissal rejected");
            require(c.germany.getPopupAlerts().stream().noneMatch(a -> a.getType() == AlertType.WarDeclaration && a.getValue().equals("Rome")), "ordinary alert was retained");
        });
        System.out.println("RESULT passed=" + passed + " failed=" + failed);
        System.exit(failed == 0 ? 0 : 1);
    }
}
