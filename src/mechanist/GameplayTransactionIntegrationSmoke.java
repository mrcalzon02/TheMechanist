package mechanist;

import java.lang.reflect.InvocationTargetException;
import java.util.Properties;
import java.util.Random;

/** Actual interaction callbacks must conserve loot and recheck live targets. */
final class GameplayTransactionIntegrationSmoke {
    public static void main(String[] args) throws Exception {
        GamePanel game = new GamePanel(); game.timer.stop();
        try {
            game.world = new World(93181L, 32, 32);
            game.active = Candidate.random(new Random(93181));
            game.playerX = 5; game.playerY = 5;
            for (char[] column : game.world.tiles) java.util.Arrays.fill(column, '.');
            MapObjectState parcel = new MapObjectState();
            parcel.id = "transaction-parcel"; parcel.type = "contract-object";
            parcel.label = "Sealed contract parcel"; parcel.stockState = "Sealed evidence parcel";
            parcel.x = 6; parcel.y = 5; parcel.glyph = 'o';
            game.world.mapObjects.add(parcel);
            invoke(game, "openContainerForObject", MapObjectState.class, parcel);
            String container = game.activeInteractionContainerId;
            require(game.containerItemCount(container) == 1, "contract parcel did not seed once");
            String unit = game.itemContainers.get(container).itemInstanceIds.get(0);
            game.playerX = 2;
            int turnBeforeRemoteTake = game.turn;
            invoke(game, "takeSelectedContainerItem");
            require(game.turn == turnBeforeRemoteTake && game.containerItemCount(container) == 1,
                    "distant Take changed loot or spent a turn");
            game.playerX = 5;
            invoke(game, "takeSelectedContainerItem");
            require(game.inventory.contains("Sealed evidence parcel") && game.containerItemCount(container) == 0,
                    "real Take callback did not move the proof");
            invoke(game, "openContainerForObject", MapObjectState.class, parcel);
            require(game.containerItemCount(container) == 0 && game.itemInstances.containsKey(unit),
                    "reopening an empty contract container manufactured another proof item");

            Properties worldSave = new Properties(); Persistence.writeWorldState(game.world, worldSave);
            World restored = new World(game.world.seed, 32, 32);
            Persistence.readWorldState(restored, worldSave);
            game.world = restored;
            parcel = restored.mapObjects.stream().filter(o -> "transaction-parcel".equals(o.id)).findFirst().orElseThrow();
            invoke(game, "openContainerForObject", MapObjectState.class, parcel);
            require(game.containerItemCount(container) == 0, "world reload regenerated previously taken proof");
            FactionContract order = new FactionContract();
            order.id = "parcel-order"; order.type = "FETCH"; order.faction = Faction.CIVIC_WARDENS;
            order.requiredTurnInItem = "Sealed evidence parcel"; order.targetName = "Sealed evidence parcel";
            order.description = "Retrieve the sealed evidence parcel.";
            order.payout = 27; order.repReward = 2; order.spawned = true;
            game.factionContracts.add(order);
            game.unlockedSkillNodes.add("investigation-trace-reading");
            game.unlockedKnowledges.add("Contract Negotiation");
            NpcEntity clerk = NpcEntity.create(Faction.CIVIC_WARDENS, restored.zoneType, 7, 5, new Random(91));
            clerk.role = "Faction Representative";
            restored.npcs.add(clerk);
            game.activeInteractionNpc = clerk;
            int script = game.carriedScript, turn = game.turn;
            game.turnInContractWithActiveNpc();
            require(!order.completed && game.carriedScript == script && game.turn == turn,
                    "a distant representative paid for mission proof");
            game.playerX = 6;
            game.turnInContractWithActiveNpc();
            require(order.completed && game.carriedScript == script + order.payout
                    && !game.itemInstances.containsKey(unit), "local mission did not consume exact proof and pay: " + game.eventLog);
            int completedTurn = game.turn;
            game.turnInContractWithActiveNpc();
            require(game.carriedScript == script + order.payout && game.turn == completedTurn,
                    "completed mission paid twice");
            verifyIssuedMissions(game, clerk);
            System.out.println("GameplayTransactionIntegrationSmoke PASS finiteProof=true persistedDepletion=true localPayout=true noReplay=true recovery=true bounty=true");
        } finally { game.shutdownRuntime(); }
    }

    private static void verifyIssuedMissions(GamePanel game, NpcEntity clerk) throws Exception {
        game.playerX = clerk.x - 1; game.playerY = clerk.y;
        game.activeInteractionNpc = clerk;
        game.acceptLocalMission("FETCH");
        FactionContract recovery = game.factionContracts.get(game.factionContracts.size() - 1);
        require("FETCH".equals(recovery.type) && recovery.spawned && !recovery.completed,
                "representative did not issue a recovery job");
        int count = game.factionContracts.size(), turn = game.turn;
        game.acceptLocalMission("BOUNTY");
        require(game.factionContracts.size() == count && game.turn == turn,
                "a second mission was accepted over ongoing work");
        MapObjectState parcel = game.world.mapObjects.stream().filter(o -> recovery.targetEntityId.equals(o.id))
                .findFirst().orElseThrow();
        collect(game, parcel);
        game.playerX = clerk.x - 1; game.playerY = clerk.y;
        game.activeInteractionNpc = clerk;
        game.turnInContractWithActiveNpc();
        require(recovery.completed && !game.inventory.contains(recovery.requiredTurnInItem),
                "generated recovery proof did not complete its mission");

        game.playerX = clerk.x - 1; game.playerY = clerk.y;
        game.acceptLocalMission("BOUNTY");
        FactionContract bounty = game.factionContracts.get(game.factionContracts.size() - 1);
        require("BOUNTY".equals(bounty.type) && bounty.spawned && !bounty.completed, "bounty was not issued");
        NpcEntity fugitive = game.world.npcById(bounty.targetEntityId);
        require(fugitive != null && fugitive.hp > 0, "bounty had no physical living target");
        String proofId = fugitive.id + "-proof";
        require(game.world.mapObjects.stream().noneMatch(o -> proofId.equals(o.id)), "living bounty already dropped proof");
        game.playerX = fugitive.x - 1; game.playerY = fugitive.y;
        game.combatX = fugitive.x; game.combatY = fugitive.y;
        game.equippedLeftHandItem = ""; game.equippedRightHandItem = "";
        game.active.stats.put("Melee", 20);
        fugitive.hp = 1;
        game.rng = new Random(1) {
            @Override public int nextInt(int bound) { return bound == 100 ? 0 : super.nextInt(bound); }
        };
        require(ActorCombatAuthority.confirmPlayer(game).outcome() == ActorCombatAuthority.Outcome.KILL,
                "actual player combat did not defeat the bounty target");
        MapObjectState chip = game.world.mapObjects.stream().filter(o -> proofId.equals(o.id))
                .findFirst().orElseThrow();
        collect(game, chip);
        game.playerX = clerk.x - 1; game.playerY = clerk.y;
        game.activeInteractionNpc = clerk;
        game.turnInContractWithActiveNpc();
        require(bounty.completed && !game.inventory.contains(bounty.requiredTurnInItem)
                && game.world.mapObjects.stream().filter(o -> proofId.equals(o.id)).count() == 1,
                "live bounty proof or reward was lost or duplicated");
    }

    private static void collect(GamePanel game, MapObjectState object) throws Exception {
        game.playerX = object.x - 1; game.playerY = object.y;
        invoke(game, "openContainerForObject", MapObjectState.class, object);
        invoke(game, "takeSelectedContainerItem");
    }

    static void invoke(GamePanel game, String name) throws Exception { invoke(game, name, null, null); }
    private static void invoke(GamePanel game, String name, Class<?> type, Object argument) throws Exception {
        var method = type == null ? GamePanel.class.getDeclaredMethod(name)
                : GamePanel.class.getDeclaredMethod(name, type);
        method.setAccessible(true);
        try { method.invoke(game, type == null ? new Object[0] : new Object[]{argument}); }
        catch (InvocationTargetException ex) {
            if (ex.getCause() instanceof Exception cause) throw cause;
            if (ex.getCause() instanceof Error cause) throw cause;
            throw ex;
        }
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private GameplayTransactionIntegrationSmoke() { }
}
