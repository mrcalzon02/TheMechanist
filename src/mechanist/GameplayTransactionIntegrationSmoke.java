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
            verifyCrafting(game);
            verifyExcavationAndSurvey(game);
            System.out.println("GameplayTransactionIntegrationSmoke PASS finiteProof=true persistedDepletion=true localPayout=true noReplay=true recovery=true bounty=true crafting=true excavatedRoom=true");
        } finally { game.shutdownRuntime(); }
    }

    private static void verifyExcavationAndSurvey(GamePanel game) {
        game.world = rockFixture();
        game.inventory.clear(); game.baseStorage.clear(); game.baseObjects.clear();
        game.roomOwnershipHistory.clear();
        game.baseClaimed = false; game.claimedRoomId = -1; game.fatigue = 0;
        game.playerX = 7; game.playerY = 5;
        int turn = game.turn;
        game.excavateLookTarget(7, 6);
        require(game.turn == turn && game.world.tiles[7][6] == '#', "unarmed excavation changed the wall");
        game.addInventoryItem("Tool bundle", null);
        game.excavateLookTarget(7, 8);
        require(game.turn == turn && game.world.tiles[7][8] == '#', "remote excavation changed the wall");
        game.excavateLookTarget(7, 6);
        game.playerY = 6;
        for (int y = 7; y <= 9; y++) {
            game.excavateLookTarget(7, y);
            game.playerY = y;
            game.excavateLookTarget(6, y); game.excavateLookTarget(8, y);
        }
        game.activateCurrentRoomControl();
        require(!game.baseClaimed && game.world.runtimeRoomIds.isEmpty(), "open alcove was surveyed without a door");
        game.playerY = 5;
        BuildRecipe door = BuildRecipe.reinforcedDoor();
        game.pendingBuildRecipe = door;
        game.buildX = 7; game.buildY = 6;
        game.supplies = door.supplyCost; game.machineParts = door.partCost;
        door.componentCosts.forEach((item, count) -> {
            for (int i = 0; i < count; i++) game.addInventoryItem(item, null);
        });
        game.confirmBuildPlacement();
        BaseObject site = game.baseObjectAt(7, 6);
        require(site != null && site.underConstruction, "real door construction did not stage");
        ProgressiveConstructionAuthority.contribute(game, site, door.baseTurns, false);
        require(!site.underConstruction && game.isDoorTile(game.world.tiles[7][6]), "staged door did not complete");
        game.playerY = 7;
        game.activateCurrentRoomControl();
        require(game.baseClaimed && game.claimedRoomId == 0 && game.world.roomFaction(0) == Faction.HIVER
                && game.world.roomIdAt(6, 9) == 0 && game.world.roomIdAt(7, 5) < 0,
                "survey failed to claim only the physical enclosure: " + game.eventLog);
        Properties saved = new Properties(); Persistence.writeWorldState(game.world, saved);
        World loaded = rockFixture(); Persistence.readWorldState(loaded, saved);
        Persistence.readWorldState(loaded, saved);
        require(loaded.rooms.size() == 1 && loaded.roomFaction(0) == Faction.HIVER
                && loaded.roomIdAt(6, 9) == 0 && loaded.tiles[6][9] == '.'
                && game.isDoorTile(loaded.tiles[7][6]), "modified terrain, room geometry or ownership did not survive reload");
    }

    private static World rockFixture() {
        World world = new World(66731L, 16, 16);
        for (char[] column : world.tiles) java.util.Arrays.fill(column, '#');
        for (int x = 5; x <= 9; x++) world.tiles[x][5] = '.';
        return world;
    }

    private static void verifyCrafting(GamePanel game) {
        game.world = new World(88911L, 16, 16);
        for (char[] column : game.world.tiles) java.util.Arrays.fill(column, '.');
        game.inventory.clear(); game.rebuildItemContainersFromLegacyLists();
        game.baseObjects.clear();
        BaseObject bench = new BaseObject("Scrap Workbench", 'w', 7, 7, 0, 0);
        game.baseObjects.add(bench);
        game.panelMode = GamePanel.PanelMode.CRAFTING;
        game.unlockedKnowledges.clear();
        game.unlockedKnowledges.add("Civilian Provisioning Patterns");
        game.unlockedKnowledges.add("Junk Fabrication Patterns");
        game.playerX = 3; game.playerY = 7;
        game.fatigue = 0;
        game.supplies = 20;
        game.selectedCraftingRecipe = CraftingRecipe.byName("Civic Emergency Ration Pack");
        int supplies = game.supplies, turn = game.turn;
        game.craftSelectedRecipe();
        require(game.turn == turn && game.supplies == supplies && game.inventory.isEmpty(),
                "remote workbench craft spent time or materials");
        game.playerX = 6;
        require(game.visibleCraftingRecipesForCurrentSurface().stream().anyMatch(r -> "Scrap Padded Coat".equals(r.name)),
                "learned doctrine did not reveal the armor recipe");
        game.addInventoryItem("Reclaimed textile bundle", null);
        int xp = game.xp;
        for (String name : new String[]{"Civic Emergency Ration Pack", "Hiver Rebar Maul", "Scrap Padded Coat"}) {
            CraftingRecipe recipe = CraftingRecipe.byName(name);
            game.selectCraftingRecipeFromPanel(recipe);
            int before = game.supplies, skillBefore = game.xp;
            game.craftSelectedRecipe();
            require(game.supplies == before - recipe.effectiveSuppliesCost() && game.xp == skillBefore + recipe.xpGain,
                    "recipe did not spend materials and award XP: " + name + " " + game.eventLog);
            require(game.itemContainers.get(GamePanel.CONTAINER_PLAYER_INVENTORY).itemInstanceIds.stream()
                    .map(game.itemInstances::get).anyMatch(i -> ItemQuality.namesMatch(i.displayName, recipe.outputBaseItem)
                            && i.provenance != null && ProductionMachineIdentityAuthority.evaluate(bench)
                                    .provenanceLabel().equals(i.provenance.producingMachine)),
                    "recipe output lacks the actual workbench provenance: " + name);
        }
        require(game.xp > xp && !game.inventory.contains("Reclaimed textile bundle"),
                "crafting did not advance progression and consume the named armor input");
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
