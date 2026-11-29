package mechanist;

/** Smoke for species-aware pet actions and honest blocked reasons. */
final class Milestone02PetInteractionFeedbackSmoke {
    public static void main(String[] args) {
        NpcEntity dog = pet("Brass", "kennel dog", "Alert");
        PetInteractionFeedbackAuthority.PetInteractionReadout dogReadout = PetInteractionFeedbackAuthority.describe(dog);
        require(dogReadout.allowed(), "non-hostile dog should allow affection");
        require("Head Pat".equals(dogReadout.actionLabel()), "dog action should be Head Pat");
        requireContains(dogReadout.feedback(), "head pat", "dog feedback");

        NpcEntity cat = pet("Mote", "ship cat", "Idle");
        require("Scritch".equals(PetInteractionFeedbackAuthority.describe(cat).actionLabel()), "cat action should be Scritch");

        NpcEntity rat = pet("Nib", "pet rat", "Curious");
        require("Nose Boop".equals(PetInteractionFeedbackAuthority.describe(rat).actionLabel()), "rat action should be Nose Boop");

        dog.state = "Hostile";
        PetInteractionFeedbackAuthority.PetInteractionReadout hostile = PetInteractionFeedbackAuthority.describe(dog);
        require(!hostile.allowed(), "hostile pet should block affection");
        requireContains(hostile.feedback(), "hostile", "hostile denial");

        NpcEntity tiny = pet("Dog", "song-rat", "Idle");
        tiny.hp = 2; tiny.combatSupport.maximumHp = 2;
        require(PetInteractionFeedbackAuthority.describe(tiny).allowed(), "healthy small animal can be handled");
        require("Nose Boop".equals(PetInteractionFeedbackAuthority.describe(tiny).actionLabel()), "species profile outranks name");
        tiny.hp = 0;
        require(!PetInteractionFeedbackAuthority.describe(tiny).allowed(), "dead pet cannot be handled");
        cat.state = "Frightened";
        require(!PetInteractionFeedbackAuthority.describe(cat).allowed(), "frightened pet should block affection");
        cat.state = "Working";
        require(!PetInteractionFeedbackAuthority.describe(cat).allowed(), "working pet should block affection");
        cat.state = "Idle"; cat.x = 5; cat.y = 5;
        World world = new World(17L, 20, 20); world.npcs.add(cat);
        require(!PetInteractionFeedbackAuthority.apply(world, cat, 1, 1).allowed() && "Idle".equals(cat.state), "remote petting must not mutate behavior");
        require(PetInteractionFeedbackAuthority.apply(world, cat, 5, 4).allowed(), "adjacent petting should work");
        world.npcs.remove(cat);
        require(!PetInteractionFeedbackAuthority.apply(world, cat, 5, 4).allowed(), "stale selection must not mutate absent animal");

        World pen = new World(18L, 24, 24);
        for (int x = 0; x < pen.w; x++) for (int y = 0; y < pen.h; y++) pen.tiles[x][y] = '.';
        NpcEntity livestock = AnimalPopulationApi.createAnimal(AnimalPopulationApi.FARM[0], Faction.HIVER, ZoneType.HAB_STACK, 8, 8, new java.util.Random(42), null);
        pen.npcs.add(livestock);
        livestock.idleBias = 2;
        livestock.lastTickTurn = 0;
        for (int turn = 1; turn <= 120; turn++) livestock.tick(pen, 1, 1, turn, false);
        require(Math.abs(livestock.x - 8) + Math.abs(livestock.y - 8) <= 2, "livestock must stay near its pen");
        require(livestock.hunger > 0 && livestock.thirst > 0, "managed animal needs must age");
        NpcEntity restored = NpcEntity.parseLine(livestock.saveLine(), pen);
        require(restored != null && restored.hunger == livestock.hunger && restored.thirst == livestock.thirst
                && restored.homeX == 8 && restored.homeY == 8 && restored.hp == livestock.hp,
                "animal care and home must survive save and reload");

        NpcEntity owner = new NpcEntity(); owner.id = "DEAD-OWNER"; owner.faction = Faction.HIVER;
        owner.x = 20; owner.y = 20; owner.hp = 0; pen.npcs.add(owner);
        NpcEntity orphan = AnimalPopulationApi.createAnimal(AnimalPopulationApi.PETS[0], Faction.HIVER, ZoneType.HAB_STACK, 4, 4, new java.util.Random(43), owner);
        pen.npcs.add(orphan);
        for (int turn = 1; turn <= 80; turn++) orphan.tickAnimal(pen, 1, 1, turn);
        require(Math.abs(orphan.x - 4) + Math.abs(orphan.y - 4) <= 2, "companion must not follow deceased handler");

        NpcEntity wild = pet("Sump rat", "wild rat", "Wary");
        wild.creatureKind = "wild-animal";
        requireContains(PetInteractionFeedbackAuthority.describe(wild).feedback(), "not a companion animal", "wild animal denial");
        requireContains(PetInteractionFeedbackAuthority.auditSummary(), "headPat+scritch+noseBoop", "pet interaction audit");
    }

    private static NpcEntity pet(String name, String profile, String state) {
        NpcEntity npc = new NpcEntity();
        npc.name = name;
        npc.role = profile;
        npc.animalProfileId = profile;
        npc.creatureKind = "pet";
        npc.state = state;
        npc.hp = 12;
        return npc;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void requireContains(String text, String expected, String label) {
        if (text == null || !text.toLowerCase(java.util.Locale.ROOT).contains(expected.toLowerCase(java.util.Locale.ROOT))) {
            throw new AssertionError("Expected " + label + " to contain '" + expected + "': " + text);
        }
    }

    private Milestone02PetInteractionFeedbackSmoke() { }
}
