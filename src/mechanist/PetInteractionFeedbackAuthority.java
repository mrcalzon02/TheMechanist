package mechanist;

import java.util.Locale;

/** Species-aware player feedback for non-hostile companion-animal interaction. */
final class PetInteractionFeedbackAuthority {
    static final String VERSION = "0.9.10kl";

    record PetInteractionReadout(boolean allowed, String actionLabel, String feedback, String resultingState) { }

    private PetInteractionFeedbackAuthority() { }

    static PetInteractionReadout describe(NpcEntity npc) {
        if (npc == null) return denied("Interact", "No pet is selected.");
        if (!npc.isAnimalActor()) return denied("Interact", "This entity is not an animal.");
        if (!npc.isPetActor()) return denied("Give space", safeName(npc) + " is not a companion animal and does not welcome handling.");

        if (npc.hp <= 0) return denied(actionLabel(npc), safeName(npc) + " is no longer alive.");
        String state = npc.state == null ? "" : npc.state.toLowerCase(Locale.ROOT);
        if (state.contains("hostile") || state.contains("attack") || state.contains("fighting")) {
            return denied(actionLabel(npc), safeName(npc) + " is hostile and will not accept contact.");
        }
        if (state.contains("injured") || state.contains("wounded") || (npc.combatSupport.maximumHp > 0 && (long) npc.hp * 4 <= npc.combatSupport.maximumHp)) {
            return denied(actionLabel(npc), safeName(npc) + " is hurt and needs careful treatment before affection.");
        }
        if (state.contains("fright") || state.contains("fear") || state.contains("panic") || state.contains("flee")) return denied(actionLabel(npc), safeName(npc) + " is frightened. Give them space.");
        if (state.contains("work") || state.contains("guard") || state.contains("patrol")) return denied(actionLabel(npc), safeName(npc) + " is working. Let them finish their duty.");
        if (state.contains("sleep")) return denied(actionLabel(npc), safeName(npc) + " is sleeping. Let them rest.");
        if (state.contains("restrained") || state.contains("caged") || state.contains("inaccessible") || state.contains("locked")) {
            return denied(actionLabel(npc), safeName(npc) + " cannot comfortably reach you while restrained.");
        }

        String action = actionLabel(npc);
        String feedback = switch (species(npc)) {
            case DOG -> "You give " + safeName(npc) + " a careful head pat. They wag or lean into your hand.";
            case CAT -> "You give " + safeName(npc) + " a gentle scritch. They blink contentedly.";
            case RODENT -> "You give " + safeName(npc) + " a tiny nose boop. Their whiskers twitch.";
            case OTHER -> "You offer " + safeName(npc) + " calm, gentle affection.";
        };
        return new PetInteractionReadout(true, action, feedback, "Content");
    }

    static PetInteractionReadout describe(World world, NpcEntity npc, int x, int y) {
        PetInteractionReadout readout = describe(npc);
        if (!readout.allowed()) return readout;
        String block = reachBlock(world, npc, x, y);
        return block.isBlank() ? readout : denied(readout.actionLabel(), block);
    }

    static String reachBlock(World world, NpcEntity npc, int x, int y) {
        if (world == null || npc == null || !world.npcs.contains(npc) || npc.hp <= 0) return "The animal is no longer available here.";
        if (Math.abs(npc.x - x) + Math.abs(npc.y - y) > 1) return "Approach " + safeName(npc) + " before handling them.";
        return "";
    }

    static PetInteractionReadout apply(World world, NpcEntity npc, int x, int y) {
        PetInteractionReadout readout = describe(world, npc, x, y);
        if (readout.allowed()) npc.state = readout.resultingState();
        return readout;
    }

    static PetInteractionReadout apply(NpcEntity npc) {
        PetInteractionReadout readout = describe(npc);
        if (readout.allowed() && npc != null) npc.state = readout.resultingState();
        return readout;
    }

    static String auditSummary() {
        return "petInteractionFeedbackAuthority version=" + VERSION
                + " actions=headPat+scritch+noseBoop+gentleAffection"
                + " denials=hostile+injured+sleeping+restrained+nonPet+dead+frightened+working+outOfReach";
    }

    private static PetInteractionReadout denied(String label, String reason) {
        return new PetInteractionReadout(false, label, PlayerFacingText.sanitize(reason), "Unchanged");
    }

    private static String actionLabel(NpcEntity npc) {
        return switch (species(npc)) {
            case DOG -> "Head Pat";
            case CAT -> "Scritch";
            case RODENT -> "Nose Boop";
            case OTHER -> "Pet";
        };
    }

    private static Species species(NpcEntity npc) {
        if (npc == null) return Species.OTHER;
        String profile = npc.animalProfileId == null ? "" : npc.animalProfileId;
        String text = profile.isBlank() ? (npc.role == null ? "" : npc.role) : profile;
        text = text.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ");
        for (String token : text.split(" +")) {
            if (java.util.Set.of("dog", "hound", "voidhound", "canid", "malamute", "mastiff", "pup").contains(token)) return Species.DOG;
            if (java.util.Set.of("cat", "feline", "kitten").contains(token)) return Species.CAT;
            if (java.util.Set.of("mouse", "rat", "rodent", "mice").contains(token)) return Species.RODENT;
        }
        return Species.OTHER;
    }

    private static String safeName(NpcEntity npc) {
        return PlayerFacingText.sanitize(npc == null || npc.name == null || npc.name.isBlank() ? "The animal" : npc.name);
    }

    private enum Species { DOG, CAT, RODENT, OTHER }
}
