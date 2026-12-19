import java.io.File;
import java.lang.reflect.*;
import java.util.*;
import com.unciv.logic.GameInfo;
import com.unciv.logic.city.City;
import com.unciv.logic.civilization.*;
import com.unciv.logic.map.mapunit.MapUnit;
import com.unciv.ui.screens.worldscreen.FrameSync;
import kotlinx.serialization.json.*;
import unciv.fs.local.*;

/** Real combat -> puppet -> original-capital recapture -> combat, plus actual client alert merging. */
public class RepeatedCityConquestRegression {
    static int passed,failed;
    interface Case { void run() throws Exception; }
    static void check(boolean yes,String reason) { if(!yes) throw new AssertionError(reason); }
    static void test(String name,Case body) {
        FrameSync.INSTANCE.stop();
        try { body.run();passed++;System.out.println("PASS "+name); }
        catch(Throwable failure) { failed++;System.out.println("FAIL "+name+": "+failure); }
    }
    static void merge(GameInfo client,String serializedCivs) throws Exception {
        Method apply=FrameSync.class.getDeclaredMethod("applyCivs",GameInfo.class,JsonArray.class); apply.setAccessible(true);
        apply.invoke(FrameSync.INSTANCE,client,(JsonArray)Json.Default.parseToJsonElement(serializedCivs));
    }
    static void receive(GameInfo client,FsOpPipeline.Outcome outcome) throws Exception {
        var state=FsJson.asObject(FsJson.asObject(FsJson.parse(outcome.simJson)).get("state"));
        merge(client,FsJson.encode(state.get("civs")));
    }
    static String alerts(City city,String... types) {
        ArrayList<Object> alerts=new ArrayList<>();
        for(String type:types) alerts.add(Map.of("type",type,"value",type.equals("CityConquered")?city.getId():"intro"));
        return FsJson.encode(List.of(Map.of("civ","Germany","alerts",alerts)));
    }
    static long pending(GameInfo game,String id) {
        return game.getCivilization("Germany").getPopupAlerts().stream()
            .filter(a->a.getType()==AlertType.CityConquered&&a.getValue().equals(id)).count();
    }
    static void close(GameInfo client,City city) {
        FrameSync.INSTANCE.notifyAlertSeen("Germany",new PopupAlert(AlertType.CityConquered,city.getId()));
        client.getCivilization("Germany").getPopupAlerts().removeIf(a->a.getType()==AlertType.CityConquered&&a.getValue().equals(city.getId()));
    }
    static Object shell(Class<?> type) throws Exception {
        // Only invoke the non-rendering handler. A headless test has no GL stage/skin.
        Class<?> unsafe=Class.forName("sun.misc.Unsafe");Field singleton=unsafe.getDeclaredField("theUnsafe");singleton.setAccessible(true);
        return unsafe.getMethod("allocateInstance",Class.class).invoke(singleton.get(null),type);
    }
    static void set(Object object,String name,Object value) throws Exception {
        Field field=object.getClass().getDeclaredField(name);field.setAccessible(true);field.set(object,value);
    }
    static Map<String,Object> clientChoice(CityConquestRegression.Context c,String choice) throws Exception {
        var screen=shell(com.unciv.ui.screens.worldscreen.WorldScreen.class);
        set(screen,"gameInfo",c.game);set(screen,"selectedGameView",new com.unciv.view.GameView(c.game,c.germany,false));
        var popup=shell(com.unciv.ui.screens.worldscreen.AlertPopup.class);set(popup,"worldScreen",screen);
        Field connected=FrameSync.class.getDeclaredField("connected");connected.setAccessible(true);
        boolean oldConnected=connected.getBoolean(FrameSync.INSTANCE);
        String oldAuthority=System.getProperty("unciv.fs.authority");
        try {
            System.setProperty("unciv.fs.authority","false");connected.setBoolean(FrameSync.INSTANCE,true);
            Method send=popup.getClass().getDeclaredMethod("sendConquerChoice",City.class,String.class);send.setAccessible(true);
            check(Boolean.TRUE.equals(send.invoke(popup,c.city,choice)),"client did not intercept the choice");
            Field queue=FrameSync.class.getDeclaredField("sendQueue");queue.setAccessible(true);Object channel=queue.get(FrameSync.INSTANCE);
            Method poll=Arrays.stream(Class.forName("kotlinx.coroutines.channels.ReceiveChannel").getMethods())
                .filter(method->method.getName().startsWith("tryReceive-")).findFirst().orElseThrow();
            Object message=poll.invoke(channel);check(message instanceof String,"client emitted no choice message");
            return FsJson.asObject(FsJson.parse((String)message));
        } finally {
            connected.setBoolean(FrameSync.INSTANCE,oldConnected);
            if(oldAuthority==null)System.clearProperty("unciv.fs.authority");else System.setProperty("unciv.fs.authority",oldAuthority);
        }
    }
    static MapUnit army(Civilization civ,City city) {
        for(var tile:FsOpHandler.toList(city.getCenterTile().getNeighbors())) {
            if(tile.isWater()||tile.isCityCenter()||tile.getMilitaryUnit()!=null) continue;
            MapUnit unit=civ.getUnits().placeUnitNearTile(tile.getPosition(),"Swordsman");
            if(unit==null)continue;
            if(unit.getTile().aerialDistanceTo(city.getCenterTile())!=1) { unit.destroy(true);continue; }
            unit.setCurrentMovement(4f);return unit;
        }
        throw new AssertionError("no adjacent capture unit placement");
    }
    static FsOpPipeline.Outcome attack(CityConquestRegression.Context c,Civilization civ) {
        MapUnit unit=army(civ,c.city); c.city.setHealth(1); FsOpHandler.refreshAllVision(c.game);
        c.session.playerId=civ.getPlayerId().isEmpty()?civ.getCivID():civ.getPlayerId();c.session.playerUUID=c.session.playerId;
        var result=c.op("unit.attack",Map.of("unitId",unit.getId(),"unitType",unit.getName(),"civ",civ.getCivName(),
            "fromX",unit.getTile().getPosition().getX(),"fromY",unit.getTile().getPosition().getY(),
            "fromAttackX",unit.getTile().getPosition().getX(),"fromAttackY",unit.getTile().getPosition().getY(),
            "toX",c.city.getLocation().getX(),"toY",c.city.getLocation().getY(),"targetCityId",c.city.getId()));
        check(result.applied,"city attack rejected: "+result.reason);
        check(unit.getTile()==c.city.getCenterTile(),"winning melee unit did not enter the city");
        return result;
    }
    static CityConquestRegression.Context cycle() throws Exception {
        var c=CityConquestRegression.fresh();var america=c.game.getCivilization("America");
        c.city=america.getCities().stream().filter(City::isOriginalCapital).findFirst().orElseThrow();
        check(c.city.getFoundingCivObject()==america,"fixture is not the original capital");
        var client=CityOwnershipVisionRegression.reload(c.room.gameState.toSaveJson());
        receive(client,attack(c,c.germany));
        check(pending(client,c.city.getId())==1,"initial conquest choice missing");
        close(client,c.city);
        check(c.choose("puppet").applied,"initial puppet failed");c.assertOwned("Germany");
        check(c.city.isPuppet(),"initial puppet state missing");
        attack(c,america);
        check(c.city.getCiv()==america&&!c.city.isPuppet()&&!c.city.getHasJustBeenConquered(),"founder did not recover/annex original capital");
        return c;
    }
    public static void main(String[] args) throws Exception {
        CityConquestRegression.root=new File(args[1]);CityConquestRegression.save=new File(args[2]);
        check(FsBootstrap.init(new File(args[0]),new File(args[1],"resources"),new File(args[1],"Saves")),"bootstrap failed");
        for(String choice:List.of("puppet","annex")) test("original capital captured again can choose "+choice,()->{
            var c=cycle();var client=CityOwnershipVisionRegression.reload(c.room.gameState.toSaveJson());
            var attack=attack(c,c.germany);
            check(c.city.getCiv().getCivName().equals("America")&&c.pending(),"fixture did not reproduce occupied tile awaiting choice");
            receive(client,attack);
            check(pending(client,c.city.getId())==1,"second conquest popup suppressed for the same city ID");
            close(client,c.city);
            var result=c.choose(choice);check(result.applied,"second choice rejected");c.assertOwned("Germany");
            client=CityOwnershipVisionRegression.receive(client,result.simJson);
            var localCity=FsTargeting.findCityById(client,c.city.getId());
            check(localCity.getCiv().getCivName().equals("Germany")&&localCity.isPuppet()==choice.equals("puppet"),"client ownership/puppet mismatch");
            check(localCity.getCiv().getViewableTiles().contains(localCity.getCenterTile()),"reconquered capital has no immediate visibility");
        });
        test("full snapshot keeps a repeated pending conquest",()->{
            var c=cycle();attack(c,c.germany);
            var client=CityOwnershipVisionRegression.reload(c.room.gameState.toSaveJson());
            Method filter=FrameSync.class.getDeclaredMethod("removeSeenAlerts",GameInfo.class);filter.setAccessible(true);filter.invoke(FrameSync.INSTANCE,client);
            check(pending(client,c.city.getId())==1,"full-state rebase erased a new conquest decision");
        });
        test("actual choice handler uses the viewer when current-player metadata names the enemy",()->{
            var c=cycle();attack(c,c.germany);c.game.setCurrentPlayer("America");c.game.setCurrentPlayerCiv(c.game.getCivilization("America"));
            var message=clientChoice(c,"puppet");
            check("civ.cityConquerChoice".equals(message.get("op")),"pending enemy capital was routed as an already-owned city");
            var result=c.op((String)message.get("op"),FsJson.asObject(message.get("data")));
            check(result.applied,"actual emitted choice rejected: "+result.reason);c.assertOwned("Germany");
        });
        test("repeated pending deltas do not duplicate conquest popup",()->{
            var c=CityConquestRegression.fresh();var client=c.game;
            for(int i=0;i<3;i++)merge(client,alerts(c.city,"CityConquered"));
            check(pending(client,c.city.getId())==1,"same pending choice duplicated");
        });
        test("server clearing a conquest removes its local pending entry",()->{
            var c=CityConquestRegression.fresh();merge(c.game,alerts(c.city,"CityConquered"));merge(c.game,alerts(c.city));
            check(pending(c.game,c.city.getId())==0,"completed conquest left a stale local choice");
            merge(c.game,alerts(c.city,"CityConquered"));check(pending(c.game,c.city.getId())==1,"new conquest never reopened");
        });
        test("legacy seen keys cannot hide a current authoritative conquest",()->{
            var c=CityConquestRegression.fresh();Field field=FrameSync.class.getDeclaredField("seenAlertKeys");field.setAccessible(true);
            ((Set<String>)field.get(FrameSync.INSTANCE)).add("Germany|CityConquered|"+c.city.getId());
            merge(c.game,alerts(c.city,"CityConquered"));check(pending(c.game,c.city.getId())==1,"legacy cache still suppresses city choice");
        });
        test("dismissed unresolved conquest is restored by authority",()->{
            var c=CityConquestRegression.fresh();c.conquer();var client=CityOwnershipVisionRegression.reload(c.room.gameState.toSaveJson());
            close(client,c.city);
            c.op("civ.alertSeen",Map.of("type","CityConquered","value",c.city.getId()));check(c.pending(),"server pending choice unexpectedly lost");
            merge(client,alerts(c.city,"CityConquered"));check(pending(client,c.city.getId())==1,"dismissal permanently hid unresolved choice");
        });
        test("one-shot introduction still stays dismissed",()->{
            var c=CityConquestRegression.fresh();var civ=c.germany;civ.getPopupAlerts().clear();
            merge(c.game,alerts(c.city,"StartIntro"));civ.getPopupAlerts().clear();merge(c.game,alerts(c.city,"StartIntro"));
            check(civ.getPopupAlerts().isEmpty(),"introduction popup repeats");
        });
        System.out.println("RESULT passed="+passed+" failed="+failed);System.exit(failed==0?0:1);
    }
}
