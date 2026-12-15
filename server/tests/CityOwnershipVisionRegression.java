import java.io.File;
import java.lang.reflect.Method;
import java.util.*;
import com.unciv.logic.GameInfo;
import com.unciv.logic.city.City;
import com.unciv.logic.civilization.Civilization;
import com.unciv.ui.screens.worldscreen.FrameSync;
import kotlinx.serialization.json.Json;
import kotlinx.serialization.json.JsonArray;
import unciv.fs.local.*;

/** Exercises the shipped client's city merger or its supported complete-state reload path. */
public class CityOwnershipVisionRegression {
    static GameInfo reload(String json) {
        GameInfo game = com.unciv.json.UncivJsonKt.json().fromJson(GameInfo.class, json);
        game.setRuleset(FsBootstrap.vanillaRuleset); game.setTransients();
        return game;
    }
    static GameInfo receive(GameInfo local, String message) throws Exception {
        Map<String,Object> state = FsJson.asObject(FsJson.asObject(FsJson.parse(message)).get("state"));
        if (Boolean.TRUE.equals(state.get("full")) && state.get("authoritativeGame") != null)
            return reload(FsJson.encode(state.get("authoritativeGame")));
        Method merge = FrameSync.class.getDeclaredMethod("applyCities", GameInfo.class, JsonArray.class);
        merge.setAccessible(true);
        JsonArray cities = (JsonArray) Json.Default.parseToJsonElement(FsJson.encode(state.get("cities")));
        merge.invoke(FrameSync.INSTANCE, local, cities);
        return local;
    }
    public static void main(String[] args) throws Exception {
        CityConquestRegression.root = new File(args[1]).getAbsoluteFile();
        CityConquestRegression.save = new File(args[2]).getAbsoluteFile();
        CityConquestRegression.require(FsBootstrap.init(new File(args[0]).getAbsoluteFile(),
            new File(CityConquestRegression.root,"resources"), new File(CityConquestRegression.root,"Saves")), "bootstrap failed");
        for (String choice : List.of("annex", "puppet", "liberate")) CityConquestRegression.test("immediate city vision after " + choice, () -> {
            CityConquestRegression.Context c = CityConquestRegression.fresh();
            if (choice.equals("liberate")) c.city.setFoundingCivObject(c.game.getCivilizations().stream()
                .filter(x -> x.getCivName().equals("Rome")).findFirst().orElseThrow());
            c.conquer();
            GameInfo client = reload(c.room.gameState.toSaveJson());
            int turnBefore = client.getTurns();
            FsOpPipeline.Outcome result = c.choose(choice);
            CityConquestRegression.require(result.applied, "choice rejected");
            String newOwner = choice.equals("liberate") ? "Rome" : "Germany";
            City serverCity = c.city;
            CityConquestRegression.require(serverCity.getCiv().getViewableTiles().contains(serverCity.getCenterTile()), "server itself lost city visibility");
            GameInfo beforeMerge = client;
            client = receive(client, result.simJson);
            CityConquestRegression.require(client == beforeMerge, "city transfer unexpectedly reloads the world during player operations");
            City city = FsTargeting.findCityById(client, serverCity.getId());
            Civilization owner = client.getCivilizations().stream().filter(x -> x.getCivName().equals(newOwner)).findFirst().orElseThrow();
            CityConquestRegression.require(city.getCiv() == owner && owner.getCities().contains(city), "city ownership did not arrive");
            CityConquestRegression.require(owner.getCache().getOurTilesAndNeighboringTiles().contains(city.getCenterTile()),
                "new owner's territory/vision cache excludes its city until the next reload");
            CityConquestRegression.require(owner.getViewableTiles().contains(city.getCenterTile()), "new owner cannot see its city");
            for (Civilization serverOwner : List.of(serverCity.getCiv(), c.game.getCivilizations().stream()
                    .filter(x -> x.getCivName().equals("America")).findFirst().orElseThrow())) {
                Civilization localOwner = client.getCivilizations().stream().filter(x -> x.getCivID().equals(serverOwner.getCivID())).findFirst().orElseThrow();
                Set<String> expected = new HashSet<>(), actual = new HashSet<>();
                serverOwner.getCache().getOurTilesAndNeighboringTiles().forEach(t -> expected.add(t.getPosition().toString()));
                localOwner.getCache().getOurTilesAndNeighboringTiles().forEach(t -> actual.add(t.getPosition().toString()));
                CityConquestRegression.require(actual.equals(expected), "territory cache disagrees with the server for " + serverOwner.getCivName());
            }
            CityConquestRegression.require(client.getTurns() == turnBefore, "visibility only recovered by advancing a turn");
        });
        CityConquestRegression.test("ordinary attacks remain incremental", () -> {
            CityConquestRegression.Context c = CityConquestRegression.fresh();
            FsOpPipeline.Outcome result = c.attack(359);
            CityConquestRegression.require(result.applied, "ordinary attack rejected");
            Map<String,Object> state = FsJson.asObject(FsJson.asObject(FsJson.parse(result.simJson)).get("state"));
            CityConquestRegression.require(!Boolean.TRUE.equals(state.get("full")), "ordinary attack unnecessarily rebuilds the world");
        });
        System.out.println("RESULT passed=" + CityConquestRegression.passed + " failed=" + CityConquestRegression.failed);
        System.exit(CityConquestRegression.failed == 0 ? 0 : 1);
    }
}
