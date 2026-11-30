package mechanist;

import java.awt.Rectangle;
import java.util.Arrays;
import java.util.Properties;
import java.util.Random;

/** Builds a pen, acquires physical animals, and resumes a reserved birth after serialization. */
final class PlayerAnimalLifecycleSmoke {
    public static void main(String[] args) {
        GamePanel game = new GamePanel(); game.timer.stop();
        try {
            game.world = fixture();
            game.active = Candidate.random(new Random(4349));
            game.playerX = 8; game.playerY = 8;
            game.carriedScript = 100;
            require(RoomOwnershipAuthority.claimCurrentRoom(game).success(), "claim pen room");
            BuildRecipe recipe = BuildRecipe.animalPen();
            game.pendingBuildRecipe = recipe;
            game.buildX = 9; game.buildY = 8; game.supplies = 2;
            recipe.componentCosts.forEach((item, count) -> {
                for (int i = 0; i < count; i++) game.addInventoryItem(item, null);
            });
            require("ok".equals(game.rawCanPlacePendingBuildAt(9, 8)), "Animal Pen cannot use normal placement");
            game.confirmBuildPlacement();
            BaseObject pen = game.baseObjectAt(9, 8);
            require(pen != null && pen.underConstruction, "pen skipped staged construction");
            ProgressiveConstructionAuthority.contribute(game, pen, recipe.baseTurns, false);
            require(!pen.underConstruction && game.supplies == 0, "pen did not finish after paid construction");

            NpcEntity stray = AnimalPopulationApi.createAnimal(AnimalPopulationApi.URBAN_WILD[0], Faction.NONE,
                    game.world.zoneType, 14, 10, new Random(11), null);
            game.world.npcs.add(stray);
            game.playerX = 13; game.playerY = 10;
            game.activeInteractionNpc = stray;
            game.acquireActiveAnimal();
            require(stray.isPetActor() && game.world.playerAnimals.containsKey(stray.id)
                    && game.world.roomIdAt(stray.x, stray.y) == room(game), "stray adoption failed");

            NpcEntity handler = NpcEntity.create(Faction.SCAVENGER, game.world.zoneType, 19, 9, new Random(12));
            handler.role = "Animal Handler"; handler.ageYears = 30;
            game.world.npcs.add(handler);
            NpcEntity dam = pig(game, "farm-0", 20, 8);
            NpcEntity sire = pig(game, "farm-1", 21, 9);
            game.playerX = 20; game.playerY = 9;
            game.activeInteractionNpc = dam;
            int script = game.carriedScript, turn = game.turn;
            game.acquireActiveAnimal();
            require(game.carriedScript == script && game.turn == turn && !game.world.playerAnimals.containsKey(dam.id),
                    "purchase bypassed faction standing");
            game.factionStanding.put(handler.faction, 10);
            game.acquireActiveAnimal();
            require(game.world.playerAnimals.containsKey(dam.id) && game.carriedScript == script - 30,
                    "eligible sale did not transfer and charge exactly once: " + game.eventLog);
            game.activeInteractionNpc = sire;
            game.playerX = 20; game.playerY = 9;
            handler.x = 19; handler.y = 9; sire.x = 21; sire.y = 9;
            game.acquireActiveAnimal();
            require(game.world.playerAnimals.containsKey(sire.id) && game.carriedScript == script - 60, "second livestock sale failed");
            int afterSale = game.turn;
            game.acquireActiveAnimal();
            require(game.turn == afterSale && game.carriedScript == script - 60, "repeated purchase charged again");

            game.activeInteractionNpc = dam;
            approach(game, dam);
            game.breedActiveAnimal();
            require(!PlayerAnimalAuthority.pending(game.world), "pregnancy started without carried feed and water");
            game.addInventoryItem("Animal feed sack", null);
            game.addInventoryItem("Water ration", null);
            game.breedActiveAnimal();
            require(PlayerAnimalAuthority.pending(game.world) && !game.inventory.contains("Animal feed sack")
                    && !game.inventory.contains("Water ration"), "breeding did not reserve a birth or consume actual care items");
            Properties checkpoint = new Properties();
            Persistence.writeWorldState(game.world, checkpoint);
            World loaded = fixture();
            Persistence.readWorldState(loaded, checkpoint);
            game.world = loaded;
            var pregnancy = loaded.playerAnimals.entrySet().stream().filter(e -> e.getValue().due() > 0).findFirst().orElseThrow();
            game.atlas = WorldAtlas.preview(game.seed, game.worldSetup);
            loaded.sectorX = loaded.sectorY = loaded.zoneX = loaded.zoneY = 1;
            loaded.floor = 4;
            game.atlas.slices[0][0][0][0][6] = loaded;
            World away = fixture();
            away.sectorX = away.sectorY = away.zoneX = away.zoneY = 1;
            away.floor = 5;
            game.atlas.slices[0][0][0][0][8] = away;
            PlayerCampStateAuthority.enter(game, away);
            game.worldTurn = pregnancy.getValue().due() - 2;
            game.waitOneTurn();
            require(loaded.playerAnimals.size() == 3, "offspring appeared before the due turn");
            game.waitOneTurn();
            require(loaded.playerAnimals.size() == 4 && !PlayerAnimalAuthority.pending(loaded)
                    && game.world == away && away.playerAnimals.isEmpty(), "offsite birth did not stay in the saved pen");
            String childId = loaded.playerAnimals.keySet().stream().filter(id -> id.startsWith("ANIMAL-BIRTH-")).findFirst().orElseThrow();
            require(loaded.npcById(childId) != null && loaded.playerAnimals.get(childId).parentage().contains(sire.id)
                    && loaded.playerAnimals.get(childId).matureOn() > game.worldTurn, "offspring identity, parentage or maturity was lost");
            Properties after = new Properties(); Persistence.writeWorldState(loaded, after);
            PlayerCampStateAuthority.enter(game, loaded);
            game.atlas = null;
            game.world = fixture(); Persistence.readWorldState(game.world, after);
            game.waitOneTurn();
            require(game.world.playerAnimals.size() == 4 && game.world.npcs.stream().filter(n -> n.id.equals(childId)).count() == 1,
                    "a completed birth repeated after another load");
            System.out.println("PlayerAnimalLifecycleSmoke PASS paidPen=true adoption=true handlerSale=true careCost=true persistedOffsiteBirth=true");
        } finally { game.shutdownRuntime(); }
    }

    private static int room(GamePanel game) { return game.claimedRoomId; }

    private static void approach(GamePanel game, NpcEntity animal) {
        game.playerX = animal.x;
        game.playerY = animal.y + 1;
    }

    private static NpcEntity pig(GamePanel game, String id, int x, int y) {
        NpcEntity n = AnimalPopulationApi.createAnimal(AnimalPopulationApi.FARM[0], Faction.SCAVENGER,
                game.world.zoneType, x, y, new Random(id.hashCode()), null);
        n.id = id; game.world.npcs.add(n); return n;
    }

    private static World fixture() {
        World world = new World(4349L, 32, 24);
        for (char[] column : world.tiles) Arrays.fill(column, '.');
        for (Rectangle rect : new Rectangle[]{new Rectangle(5, 5, 8, 8), new Rectangle(17, 5, 8, 8)}) {
            int id = world.rooms.size();
            world.rooms.add(rect); world.roomProfiles.add(RoomProfile.generic());
            world.roomFactions.add(id == 0 ? Faction.NONE : Faction.SCAVENGER); world.roomSpecials.add(false);
            for (int x = rect.x; x < rect.x + rect.width; x++) for (int y = rect.y; y < rect.y + rect.height; y++)
                world.roomIds[x][y] = id;
        }
        return world;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }
    private PlayerAnimalLifecycleSmoke() { }
}
