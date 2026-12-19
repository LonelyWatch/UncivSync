import java.io.*;
import java.lang.reflect.*;
import java.util.*;
import com.unciv.ui.screens.worldscreen.FrameSync;
import unciv.fs.local.*;

/** Real room, protocol and client regressions; no sockets are opened. */
public class SpectatorSyncRegression {
    static final String WATCHER = "22222222-3333-4444-8555-666666666666";
    static int passed, failed;
    interface Case { void run() throws Exception; }
    static class CaptureSocket extends java.net.Socket {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        public InputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
        public OutputStream getOutputStream() { return bytes; }
    }
    static void check(boolean value, String reason) { if (!value) throw new AssertionError(reason); }
    static void test(String name, Case body) {
        try { body.run(); passed++; System.out.println("PASS " + name); }
        catch(Throwable error) { failed++; System.out.println("FAIL " + name + ": " + error); }
    }
    static CityConquestRegression.Context fresh() throws Exception {
        var c = CityConquestRegression.fresh();
        c.room.sessions.add(c.session); c.room.knownHumanPlayers.add(c.session.playerId);
        c.room.hostPlayerId = c.session.playerId;
        return c;
    }
    static FsSession watcher(CityConquestRegression.Context c, boolean explicit) throws Exception {
        FsSession s = new FsSession(new CaptureSocket(),c.room.server);
        s.room = c.room; s.playerId = WATCHER; s.playerUUID = WATCHER; s.spectator = explicit;
        return s;
    }
    static int count(FsRoom room, String method) throws Exception {
        Method m = FsServer.class.getDeclaredMethod(method,FsRoom.class); m.setAccessible(true);
        return (int)m.invoke(room.server,room);
    }
    static Field clientField(String name) throws Exception {
        Field field = FrameSync.class.getDeclaredField(name); field.setAccessible(true); return field;
    }
    public static void main(String[] args) throws Exception {
        CityConquestRegression.root = new File(args[1]); CityConquestRegression.save = new File(args[2]);
        check(FsBootstrap.init(new File(args[0]),new File(args[1],"resources"),new File(args[1],"Saves")),"bootstrap failed");
        test("legacy unknown player is classified as spectator before registration", () -> {
            var c=fresh(); var s=watcher(c,false); c.room.addSession(s);
            check(s.spectator,"missing spectator URL flag registers a fake player");
            check(!c.room.knownHumanPlayers.contains(WATCHER),"spectator entered participant roster");
        });
        test("first spectator never becomes host or keeps a room active", () -> {
            var c=fresh(); c.room.sessions.clear(); c.room.knownHumanPlayers.clear(); c.room.hostPlayerId=null;
            var s=watcher(c,true); c.room.addSession(s);
            check(c.room.hostPlayerId==null,"spectator became host");
            check(!c.room.hasOnlineHuman(),"spectator counts as online human");
        });
        test("turn status excludes connected and stale spectator rows", () -> {
            var c=fresh(); var s=watcher(c,true); c.room.sessions.add(s);
            c.room.knownHumanPlayers.add(WATCHER); c.room.knownHumanPlayers.add("stale-watcher");
            c.room.readyPlayers.addAll(List.of(c.session.playerId,WATCHER,"stale-watcher"));
            var msg=FsJson.asObject(FsJson.parse(FsProtocol.turnStatusJson(c.room)));
            check(FsJson.asList(msg.get("readyPlayers")).equals(List.of(c.session.playerId)),"observer survives readiness projection");
            check(FsJson.asList(msg.get("onlinePlayers")).size()==1,"observer appears in acting player list");
        });
        test("contaminated roster cannot inflate readiness threshold", () -> {
            var c=fresh(); c.room.knownHumanPlayers.add(WATCHER);
            check(count(c.room,"humanPlayerCount")==1,"stale observer blocks the turn");
            check(count(c.room,"knownHumanCount")==1,"stale observer changes solo/multiplayer branch");
        });
        test("observer turn messages never mark ready or record action timing", () -> {
            var c=fresh(); var s=watcher(c,true); c.room.sessions.add(s);
            c.room.knownHumanPlayers.add(c.game.getCivilization("Rome").getPlayerId());
            c.room.settling=true;
            for(String type:List.of("nextTurn","turnReady","uncompleteTurn"))
                c.room.server.handleMessage(s,FsJson.encode(Map.of("type",type)));
            check(!c.room.readyPlayers.contains(WATCHER),"observer nextTurn added ready entry");
            check(!c.room.playerTurnDurations.containsKey(WATCHER),"observer counted as an acting player");
        });
        test("all real players ready starts settlement without observer acknowledgement", () -> {
            var c=fresh(); var s=watcher(c,true); c.room.sessions.add(s);
            String rome=c.game.getCivilization("Rome").getPlayerId();
            c.room.knownHumanPlayers.addAll(List.of(rome,WATCHER));
            c.room.readyPlayers.addAll(List.of(rome,c.session.playerId));
            c.game.getGameParameters().setFsSettleLockSeconds(10);
            Field scheduler=FsServer.class.getDeclaredField("scheduled"); scheduler.setAccessible(true);
            try {
                Method advance=FsServer.class.getDeclaredMethod("checkTurnAdvance",FsRoom.class); advance.setAccessible(true);
                advance.invoke(c.room.server,c.room);
                check(c.room.settling,"real players still wait for spectator's Next Turn");
            } finally { ((java.util.concurrent.ScheduledExecutorService)scheduler.get(c.room.server)).shutdownNow(); }
        });
        test("spectator cannot operate even when sharing a civilization's ID", () -> {
            var c=fresh(); c.session.spectator=true; var city=c.germany.getCities().get(0); String old=city.getName();
            var result=FsOpPipeline.process(c.room,c.session,"city.rename",Map.of("cityId",city.getId(),"civ","Germany","name","forbidden"));
            check(!result.applied && city.getName().equals(old),"observer operated a civilization");
        });
        test("stale observer readiness cannot replace a real player's acknowledgement", () -> {
            var c=fresh(); c.room.sessions.add(watcher(c,true));
            c.room.knownHumanPlayers.add(c.game.getCivilization("Rome").getPlayerId());
            c.room.readyPlayers.addAll(List.of(c.session.playerId,WATCHER));
            Field scheduler=FsServer.class.getDeclaredField("scheduled"); scheduler.setAccessible(true);
            try {
                Method advance=FsServer.class.getDeclaredMethod("checkTurnAdvance",FsRoom.class); advance.setAccessible(true);
                advance.invoke(c.room.server,c.room);
                check(!c.room.settling,"observer readiness substituted for missing real player");
            } finally { ((java.util.concurrent.ScheduledExecutorService)scheduler.get(c.room.server)).shutdownNow(); }
        });
        test("observer reconnect cleans previous phantom participant and readiness", () -> {
            var c=fresh(); c.room.knownHumanPlayers.add(WATCHER); c.room.readyPlayers.add(WATCHER);
            var s=watcher(c,true); c.room.addSession(s); c.room.removeSession(s);
            check(!c.room.knownHumanPlayers.contains(WATCHER) && !c.room.readyPlayers.contains(WATCHER),"phantom observer survived reconnect");
            check(!c.room.offlineSince.containsKey(WATCHER),"observer started a readiness grace period");
        });
        test("real player's readiness survives reconnect", () -> {
            var c=fresh(); c.room.readyPlayers.add(c.session.playerId);
            var replacement=new FsSession(new CaptureSocket(),c.room.server);
            replacement.room=c.room; replacement.playerId=c.session.playerId; replacement.playerUUID=c.session.playerUUID;
            c.room.addSession(replacement);
            check(!replacement.spectator && c.room.readyPlayers.contains(replacement.playerId),"real player's readiness lost");
        });
        test("spectator receives successive authoritative turn snapshots without sending ready", () -> {
            var c=fresh(); var s=watcher(c,true); c.room.addSession(s);
            CaptureSocket socket=(CaptureSocket)s.socket; socket.bytes.reset();
            for(int i=0;i<2;i++) {
                c.game.setTurns(c.game.getTurns()+1); c.room.currentTurn=c.game.getTurns();
                c.room.broadcast(c.room.gameState.buildFullAuthoritativeSimMessage(++c.room.stateRevision));
            }
            var in=new ByteArrayInputStream(socket.bytes.toByteArray());
            int first=FsJson.integer(FsJson.asObject(FsJson.parse(FsWsFrame.read(in).text())).get("turn"));
            int second=FsJson.integer(FsJson.asObject(FsJson.parse(FsWsFrame.read(in).text())).get("turn"));
            check(second==first+1 && !c.room.readyPlayers.contains(WATCHER),"watcher needs an acknowledgement to follow turns");
        });
        test("client sends spectator flag and suppresses ready/actions", () -> {
            Field role=clientField("isSpectating"); Object original=role.get(FrameSync.INSTANCE);
            try {
                role.setBoolean(FrameSync.INSTANCE,true);
                Method url=FrameSync.class.getDeclaredMethod("fsUrl"); url.setAccessible(true);
                check(((String)url.invoke(FrameSync.INSTANCE)).contains("spectator=true"),"URL lost spectator role");
                FrameSync.INSTANCE.sendNextTurn(); FrameSync.INSTANCE.sendTurnReady(); FrameSync.INSTANCE.sendUncompleteTurn();
                check(!FrameSync.INSTANCE.getMyTurnFinished(),"spectator entered finished-turn state");
                check(!clientField("pendingTurnReady").getBoolean(FrameSync.INSTANCE),"spectator queued automatic turn-ready");
                check(!FrameSync.INSTANCE.canSendOp("city.rename"),"spectator sends game actions");
            } finally { role.set(FrameSync.INSTANCE,original); }
        });
        System.out.println("RESULT passed="+passed+" failed="+failed);
        System.exit(failed==0?0:1);
    }
}
