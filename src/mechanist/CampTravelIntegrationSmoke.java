package mechanist;

import java.awt.Rectangle;
import java.util.Arrays;
import java.util.Random;

/** Exercises real stair actions with a camp, stored units and an assigned facility. */
final class CampTravelIntegrationSmoke {
    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            var root = java.nio.file.Files.createTempDirectory("mechanist-camp-journey-").toAbsolutePath();
            String executable = java.nio.file.Path.of(System.getProperty("java.home"), "bin",
                    System.getProperty("os.name", "").toLowerCase().contains("win") ? "java.exe" : "java").toString();
            Process child = new ProcessBuilder(executable, "-Djava.awt.headless=true",
                    "-Dmechanist.storage.root=" + root,
                    "-Djava.io.tmpdir=" + java.nio.file.Path.of(System.getProperty("java.io.tmpdir")).toAbsolutePath(),
                    "-cp", System.getProperty("java.class.path"), CampTravelIntegrationSmoke.class.getName(), "--child")
                    .inheritIO().start();
            if (!child.waitFor(300, java.util.concurrent.TimeUnit.SECONDS)) {
                child.destroyForcibly().waitFor(); throw new AssertionError("camp journey timed out: " + root);
            }
            require(child.exitValue() == 0, "camp journey failed: " + root);
            try (var paths = java.nio.file.Files.walk(root)) {
                for (var path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) java.nio.file.Files.delete(path);
            }
            return;
        }
        require(args.length == 1 && "--child".equals(args[0]), "unknown camp journey arguments");
        GamePanel game = new GamePanel();
        game.timer.stop();
        try {
            WorldSetupSettings setup = WorldSetupSettings.standard(); setup.zoneSize = 0;
            game.worldSetup = setup;
            game.seed = 731113L;
            game.atlas = WorldAtlas.preview(game.seed, setup);
            var sites = MultiFloorBuildingPlacementAuthority.planSites(game.seed, 1, 1, 2, 2, 500, 500);
            World lower = level(2, sliceSeed(game.seed, 2), sites), upper = level(3, sliceSeed(game.seed, 3), sites);
            game.atlas.slices[0][0][1][1][2] = lower;
            game.atlas.slices[0][0][1][1][4] = upper;
            game.atlas.floor = 2;
            game.world = lower;
            game.active = Candidate.random(new Random(73));
            game.screen = GamePanel.Screen.GAME;
            Rectangle stair = sites.get(0).translate(sites.get(0).blueprint().plate(2)
                    .space(VerticalBuildingBlueprintAuthority.Use.STAIRWELL).bounds());
            game.playerX = stair.x + 1; game.playerY = stair.y + 1;
            game.baseClaimed = true; game.claimedRoomId = 0;
            game.baseX = game.playerX; game.baseY = game.playerY;
            BaseObject cot = new BaseObject("Home cot", 'c', game.playerX + 3, game.playerY, 0, 0);
            game.baseObjects.add(cot);
            game.scavengeCooldownUntilTurn.put(42, 100);
            game.baseStorage.add("Machine part");
            game.rebuildItemContainersFromLegacyLists();
            String unit = game.itemContainers.get(GamePanel.CONTAINER_BASE_STORAGE).itemInstanceIds.get(0);
            String factionId = SaveEfficiencyAuthority.playerFactionIdFor(game, SaveEfficiencyAuthority.playerIdFor(game));
            require(MultiFloorBuildingTransitAuthority.handlePlayerFloorKey(game, 1), "stairs did not handle ascent");
            require(game.world == upper, "ascent did not reach the destination floor");
            require(game.baseObjects.isEmpty() && game.baseStorage.isEmpty() && !game.baseClaimed,
                    "camp, storage or room ownership teleported to another floor");
            require(game.itemInstances.containsKey(unit), "stored unit was destroyed when leaving the camp");
            require(game.playerFaction() == Faction.HIVER, "leaving camp erased faction membership");
            require(factionId.equals(SaveEfficiencyAuthority.playerFactionIdFor(game, SaveEfficiencyAuthority.playerIdFor(game))),
                    "leaving camp changed faction identity");
            require(game.scavengeCooldownUntilTurn.isEmpty(), "room-local cooldowns leaked between floors");
            game.addInventoryItem("Wire bundle", null);
            int carried = game.inventory.size(), instances = game.itemInstances.size();
            require(game.transferContainerItemByName(GamePanel.CONTAINER_PLAYER_INVENTORY, game.inventory,
                    "Wire bundle", GamePanel.CONTAINER_BASE_STORAGE, "Base storage", game.baseStorage, "stash") == null
                    && game.inventory.size() == carried && game.itemInstances.size() == instances,
                    "actual remote storage transfer bypassed access authority or mutated its source");
            require(ActorAccessAuthority.containerTransferProblem(game, GamePanel.CONTAINER_PLAYER_INVENTORY,
                    GamePanel.CONTAINER_BASE_STORAGE, "stash") != null, "remote camp storage accepted a deposit");
            game.writeSaveFile(1, false);
            var slot = new java.util.Properties();
            try (var in = java.nio.file.Files.newInputStream(SaveSlotSurfaceApi.savePathForSlot(1))) { slot.load(in); }
            String campKey = "base.camp.v1." + PlayerCampStateAuthority.key(lower);
            var corrupted = new java.util.Properties(); corrupted.putAll(slot);
            corrupted.setProperty(campKey, "not base64");
            requireRejectedCamp(game, corrupted, "malformed camp payload");
            String storedId = PlayerCampStateAuthority.storage(PlayerCampStateAuthority.key(lower));
            ContainerRecord removed = game.itemContainers.remove(storedId);
            try { requireRejectedCamp(game, slot, "missing stored camp container"); }
            finally { game.itemContainers.put(storedId, removed); }
            GamePanel resumed = new GamePanel(); resumed.timer.stop();
            try {
                require(resumed.loadSaveSlot(1, "camp journey from another floor"), "offsite campaign did not load");
                require(!resumed.baseClaimed && resumed.baseObjects.isEmpty() && resumed.baseStorage.isEmpty(),
                        "loading offsite materialized the home camp on the wrong floor");
                require(MultiFloorBuildingTransitAuthority.handlePlayerFloorKey(resumed, -1)
                        && resumed.world.floor == 2 && resumed.baseClaimed && resumed.baseObjects.size() == 1,
                        "real return after disk load lost the home camp");
                require(resumed.itemContainers.get(GamePanel.CONTAINER_BASE_STORAGE).itemInstanceIds.equals(java.util.List.of(unit))
                        && factionId.equals(SaveEfficiencyAuthority.playerFactionIdFor(resumed, SaveEfficiencyAuthority.playerIdFor(resumed))),
                        "disk load changed storage units or faction identity");
            } finally { resumed.shutdownRuntime(); }
            require(MultiFloorBuildingTransitAuthority.handlePlayerFloorKey(game, -1), "stairs did not handle descent");
            require(game.world == lower && game.baseClaimed && game.baseObjects.size() == 1
                    && "Home cot".equals(game.baseObjects.get(0).name), "returning lost the camp or cot");
            require(game.baseStorage.equals(java.util.List.of("Machine part"))
                    && game.itemContainers.get(GamePanel.CONTAINER_BASE_STORAGE).itemInstanceIds.equals(java.util.List.of(unit)),
                    "returning duplicated or replaced the stored unit");
            require(game.scavengeCooldownUntilTurn.get(42) == 100, "returning discarded room-local cooldowns");
            verifyOffsiteWork(game, lower, upper);
            System.out.println("CampTravelIntegrationSmoke PASS realStairs=true localCamp=true exactStoredUnit=true factionContinuity=true offsiteDiskSave=true");
        } finally { game.shutdownRuntime(); }
    }

    private static void verifyOffsiteWork(GamePanel game, World lower, World upper) {
        int stairX = game.playerX, stairY = game.playerY;
        int room = lower.rooms.size();
        lower.rooms.add(new Rectangle(18, 18, 8, 8));
        while (lower.roomProfiles.size() <= room) lower.roomProfiles.add(RoomProfile.generic());
        while (lower.roomFactions.size() <= room) lower.roomFactions.add(Faction.NONE);
        while (lower.roomSpecials.size() <= room) lower.roomSpecials.add(false);
        for (int x = 18; x < 26; x++) for (int y = 18; y < 26; y++) {
            lower.tiles[x][y] = '.'; lower.roomIds[x][y] = room;
        }
        game.baseClaimed = false;
        game.playerX = 20; game.playerY = 20;
        require(RoomOwnershipAuthority.claimCurrentRoom(game).success(), "could not claim test workshop");
        BaseObject machine = new BaseObject("Offsite workbench", 'w', 21, 20, 0, 0);
        machine.qualityName = "Archeotech"; machine.integrity = 7; machine.capacity = 13;
        game.baseObjects.add(machine); lower.tiles[machine.x][machine.y] = machine.symbol;
        FactionRecipeVariant variant = FactionRecipeVariantApi.generatedFactionVariants().stream()
                .filter(v -> !v.itemInputs.isEmpty() && v.equipmentRequirements.isEmpty())
                .filter(v -> {
                    game.unlockedKnowledges.add(v.requiredKnowledge);
                    return ControlledProductionJobAuthority.assignmentProblem(game, machine, v) == null;
                }).findFirst().orElseThrow();
        NpcEntity smith = worker(game, "Camp Smith", 21, 21);
        NpcEntity builder = worker(game, "Camp Builder", 23, 20);
        smith.role = "Forge worker";
        machine.assignedRecipe = ControlledProductionJobAuthority.assignmentKey(variant);
        machine.assignedWorker = smith.name;
        machine.productionQueueTarget = machine.productionQueueRemaining = 2;
        // One run has genuine camp stock. The second run has only carried supplies.
        game.baseStorage.clear();
        variant.itemInputs.forEach((name, count) -> {
            for (int i = 0; i < count; i++) {
                game.baseStorage.add(name);
                game.addInventoryItem(name, null);
            }
        });
        BaseObject site = ProgressiveConstructionAuthority.createPrepaidSite(BuildRecipe.cot(), 24, 20);
        site.constructionLaborRequired = 3; site.assignedWorker = builder.name;
        game.baseObjects.add(site);
        ProgressiveConstructionAuthority.syncSiteTile(game, site);
        game.rebuildItemContainersFromLegacyLists();
        var carried = new java.util.ArrayList<>(game.itemContainers.get(GamePanel.CONTAINER_PLAYER_INVENTORY).itemInstanceIds);
        game.playerX = stairX; game.playerY = stairY;
        require(MultiFloorBuildingTransitAuthority.handlePlayerFloorKey(game, 1) && game.world == upper,
                "offsite automation departure failed");
        for (int i = 0; i < 30 && (machine.productionQueueRemaining == 2 || site.underConstruction); i++)
            game.waitOneTurn();
        require(machine.productionQueueRemaining == 1 && !site.underConstruction
                && lower.tiles[site.x][site.y] == 'c' && machine.capacity == 13,
                "real offsite turns failed to complete one local batch and one crew-built cot");
        for (int i = 0; i < 3; i++) game.waitOneTurn();
        require(game.world == upper && game.playerX == stairX && game.playerY == stairY
                && game.baseObjects.isEmpty() && game.baseStorage.isEmpty() && machine.productionQueueRemaining == 1
                && game.itemContainers.get(GamePanel.CONTAINER_PLAYER_INVENTORY).itemInstanceIds.equals(carried),
                "offsite work leaked map state or consumed belongings carried on another floor");
        String storage = PlayerCampStateAuthority.storage(PlayerCampStateAuthority.key(lower));
        var output = game.itemContainers.get(storage).itemInstanceIds.stream().map(game.itemInstances::get)
                .filter(i -> i.provenance != null && i.provenance.productionMode.contains(smith.name))
                .map(i -> i.id).toList();
        require(!output.isEmpty(), "remote batch produced no identified units");
        game.writeSaveFile(2, false);
        GamePanel resumed = new GamePanel(); resumed.timer.stop();
        try {
            require(resumed.loadSaveSlot(2, "offsite staffed work"), "offsite production save did not load");
            require(resumed.world.floor == 3 && resumed.baseObjects.isEmpty(), "loaded an offsite facility on the wrong floor");
            resumed.waitOneTurn();
            require(resumed.itemContainers.get(storage).itemInstanceIds.equals(output), "offsite reload duplicated or replaced output");
            require(MultiFloorBuildingTransitAuthority.handlePlayerFloorKey(resumed, -1)
                    && resumed.world.floor == 2 && resumed.baseObjectAt(24, 20).symbol == 'c'
                    && resumed.baseObjectAt(21, 20).capacity == 13,
                    "returning after disk load lost completed work or changed machine capacity");
        } finally { resumed.shutdownRuntime(); }
        System.out.println("Camp automation PASS staffedBatch=true crewBuiltCot=true carriedInputsProtected=true savedOutput=true");
    }

    private static NpcEntity worker(GamePanel game, String name, int x, int y) {
        NpcEntity npc = NpcEntity.create(Faction.HIVER, game.world.zoneType, x, y, new Random(name.hashCode()));
        npc.name = name; npc.role = "Resident"; npc.ageYears = 30; npc.state = "Idle"; npc.idleBias = 1;
        game.world.npcs.add(npc);
        game.factionRecruits.add(RecruitWorker.fromNpc(npc, game.factionRecruits.size() + 1));
        return npc;
    }

    private static void requireRejectedCamp(GamePanel game, java.util.Properties save, String description) {
        try { PlayerCampStateAuthority.read(game, save); }
        catch (IllegalStateException expected) { return; }
        throw new AssertionError("Accepted " + description);
    }

    private static long sliceSeed(long seed, int floor) {
        return seed ^ 1000003L ^ 9176L ^ (2*131071L) ^ (2*524287L) ^ (floor*8191L) ^ 0xFACEL;
    }

    private static World level(int floor, long seed, java.util.List<MultiFloorBuildingPlacementAuthority.Site> sites) {
        World world = new World(seed, 500, 500);
        world.sectorX = world.sectorY = 1; world.zoneX = world.zoneY = 2;
        world.floor = floor; world.zoneType = ZoneType.HAB_STACK;
        for (char[] column : world.tiles) Arrays.fill(column, '#');
        Rectangle plaza = world.centralPlazaRect(); world.carve(plaza); world.rooms.add(plaza);
        RoadGridIntegrationAuthority.apply(world, new Random(seed));
        world.buildingSites = sites;
        MultiFloorBuildingPlacementAuthority.stampFloor(world);
        return world;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
}
