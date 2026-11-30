package mechanist;

import java.awt.Point;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Properties;
import java.util.Random;
import java.util.Set;

/** Player custody and breeding of physical animals kept in a claimed enclosure. */
final class PlayerAnimalAuthority {
    static final String ENCLOSURE = "Animal Pen";
    static final int CAPACITY = 4;
    static final int GESTATION = GamePanel.TURNS_PER_HOUR;
    static final int MATURITY = 3 * GamePanel.TURNS_PER_HOUR;
    private static final Set<String> BREEDABLE = Set.of("starch-hog", "vat-goat", "ploin-fowl",
            "lap-malamute", "song-rat", "mutant-scrag-pup", "feral-arcology-dog", "hiver-tin-lizard");
    private static final String SAVE_KEY = "world.playerAnimals.v1";

    record Custody(String owner, int room, String source, long matureOn,
                   boolean female, String sire, long due, String parentage) {
        Custody pregnancy(String partner, long turn) {
            return new Custody(owner, room, source, matureOn, female, partner, turn, parentage);
        }
    }
    record Quote(String action, String problem, NpcEntity seller, int price) { }
    private PlayerAnimalAuthority() { }

    static Quote quote(GamePanel game, NpcEntity animal) {
        if (game.world == null || animal == null || !animal.isAnimalActor()
                || game.world.playerAnimals.containsKey(animal.id)) return null;
        boolean stray = "feral-arcology-dog".equals(animal.animalProfileId) && "wild-animal".equals(animal.creatureKind)
                && animal.faction == Faction.NONE && animal.companionOf.isBlank()
                && game.world.roomFaction(game.world.roomIdAt(animal.x, animal.y)) == Faction.NONE;
        if (!stray && !(animal.isPetActor() || "farm-animal".equals(animal.creatureKind))) return null;
        String action = stray ? "Adopt" : "Buy Animal";
        String block = PetInteractionFeedbackAuthority.reachBlock(game.world, animal, game.playerX, game.playerY);
        if (!block.isBlank()) return new Quote(action, block, null, 0);
        if (!safeToHandle(animal)) return new Quote(action, "This animal cannot be safely moved.", null, 0);
        if (pen(game) == null) return new Quote(action, "Build an Animal Pen inside your claimed room first.", null, 0);
        if (occupied(game.world, game.claimedRoomId) >= CAPACITY || openPenTile(game, game.claimedRoomId) == null)
            return new Quote(action, "Your enclosure has no room for another animal.", null, 0);
        if (stray) return new Quote(action, "", null, 0);
        NpcEntity seller = seller(game, animal);
        int price = animal.isPetActor() ? 20 : 30;
        if (seller == null) return new Quote(action, "Only a nearby authorized handler or breeder can sell this animal.", null, price);
        if (!game.playerIsFactionMember(seller.faction) && seller.faction != Faction.NONE
                && game.factionStanding.getOrDefault(seller.faction, 0) < 10)
            return new Quote(action, "The handler requires faction standing of 10.", seller, price);
        if (game.temporaryHostileTurns.getOrDefault(seller.faction, 0) > game.turn)
            return new Quote(action, "Faction hostilities block this sale.", seller, price);
        if (game.carriedScript < price) return new Quote(action, "Need " + price + " script.", seller, price);
        return new Quote(action, "", seller, price);
    }

    private static NpcEntity seller(GamePanel game, NpcEntity animal) {
        int room = game.world.roomIdAt(animal.x, animal.y);
        if (room < 0) return null;
        Faction roomOwner = game.world.roomFaction(room);
        return game.world.npcs.stream().filter(n -> n.hp > 0 && !n.isAnimalActor() && !n.isMinorActor()
                && safeToHandle(n) && game.world.roomIdAt(n.x, n.y) == room
                && Math.abs(n.x - game.playerX) + Math.abs(n.y - game.playerY) <= 1
                && FactionIdentityAuthority.sameFamily(n.faction, animal.faction)
                && (roomOwner == Faction.NONE || FactionIdentityAuthority.sameFamily(n.faction, roomOwner))
                && (animal.companionOf.isBlank() || animal.companionOf.equals(n.id))
                && isAnimalSeller(n.role)).min(Comparator.comparing(n -> n.id)).orElse(null);
    }

    private static boolean isAnimalSeller(String role) {
        String name = role == null ? "" : role.toLowerCase(Locale.ROOT);
        return name.contains("animal handler") || name.contains("breeder") || name.contains("pet vendor")
                || name.contains("kennel handler") || name.contains("farm trader");
    }

    static String acquire(GamePanel game, NpcEntity animal) {
        Quote quote = quote(game, animal);
        if (quote == null) return "This animal is unavailable for transfer.";
        if (!quote.problem.isBlank()) return quote.problem;
        Point tile = openPenTile(game, game.claimedRoomId);
        if (tile == null || !game.spendImperialScript(quote.price)) return "The transfer could not be completed.";
        String source = quote.seller == null ? "Adopted stray" : "Bought from " + quote.seller.name;
        if ("wild-animal".equals(animal.creatureKind)) {
            animal.creatureKind = "pet"; animal.symbol = 'p'; animal.role = "Pet - adopted arcology dog";
        }
        game.world.playerAnimals.put(animal.id, new Custody(SaveEfficiencyAuthority.playerIdFor(game),
                game.claimedRoomId, source, game.worldTurn, sex(animal.id), "", 0, ""));
        house(game.world, animal, tile);
        return null;
    }

    static String breed(GamePanel game, NpcEntity animal) {
        String block = PetInteractionFeedbackAuthority.reachBlock(game.world, animal, game.playerX, game.playerY);
        if (!block.isBlank()) return block;
        Custody selected = game.world.playerAnimals.get(animal.id);
        if (!ready(game, animal, selected) || pen(game) == null) return "Breeding requires a mature, healthy animal in your own pen.";
        NpcEntity partner = game.world.npcs.stream().filter(n -> n != animal && animal.animalProfileId.equals(n.animalProfileId))
                .filter(n -> {
                    Custody other = game.world.playerAnimals.get(n.id);
                    return ready(game, n, other) && selected.female != other.female;
                }).min(Comparator.comparing(n -> n.id)).orElse(null);
        if (partner == null) return "No mature, healthy partner of the same species and opposite sex is housed here.";
        if (occupied(game.world, game.claimedRoomId) >= CAPACITY) return "The pen needs a free space for offspring.";
        int feed = -1, water = -1;
        for (int i = 0; i < game.inventory.size(); i++) {
            String item = game.inventory.get(i);
            if (ItemQuality.namesMatch(item, "Animal feed sack")) feed = i;
            if (ItemQuality.namesMatch(item, "Water bottle") || ItemQuality.namesMatch(item, "Water ration")
                    || ItemQuality.namesMatch(item, "Sealed water ration")) water = i;
        }
        if (feed < 0 || water < 0) return "Carry one animal feed sack and one clean water ration for breeding.";
        game.inventory.remove(Math.max(feed, water)); game.inventory.remove(Math.min(feed, water));
        game.rebuildItemContainersFromLegacyLists();
        NpcEntity dam = selected.female ? animal : partner, sire = selected.female ? partner : animal;
        Custody home = game.world.playerAnimals.get(dam.id);
        game.world.playerAnimals.put(dam.id, home.pregnancy(sire.id, game.worldTurn + GESTATION));
        return null;
    }

    private static boolean ready(GamePanel game, NpcEntity animal, Custody custody) {
        return custody != null && custody.owner.equals(SaveEfficiencyAuthority.playerIdFor(game))
                && custody.room == game.claimedRoomId && game.world.roomIdAt(animal.x, animal.y) == custody.room
                && custody.due == 0 && custody.matureOn <= game.worldTurn && BREEDABLE.contains(animal.animalProfileId)
                && animal.hp > 0 && safeToHandle(animal) && animal.hunger <= 6 && animal.thirst <= 6;
    }

    static boolean pending(World world) {
        return world.playerAnimals.values().stream().anyMatch(c -> c.due > 0);
    }

    static void tick(GamePanel game) {
        if (!pending(game.world) || pen(game) == null) return;
        for (var entry : new ArrayList<>(game.world.playerAnimals.entrySet())) {
            Custody home = entry.getValue();
            if (home.due == 0 || home.due > game.worldTurn || home.room != game.claimedRoomId
                    || !home.owner.equals(SaveEfficiencyAuthority.playerIdFor(game))) continue;
            NpcEntity dam = game.world.npcById(entry.getKey());
            if (dam == null || dam.hp <= 0) {
                game.world.playerAnimals.put(entry.getKey(), home.pregnancy("", 0));
                continue;
            }
            Point tile = openPenTile(game, home.room);
            if (tile == null || dam.hunger > 14 || dam.thirst > 14) continue;
            String id = "ANIMAL-BIRTH-" + dam.id + "-" + home.due;
            if (game.world.npcById(id) == null) {
                Random random = new Random(Objects.hash(game.world.seed, id));
                AnimalProfile profile = new AnimalProfile(dam.animalProfileId, dam.name, dam.creatureKind, dam.role,
                        "Penned", "freehold", dam.combatSupport.maximumHp, dam.portraitIndex, 0);
                NpcEntity young = AnimalPopulationApi.createAnimal(profile, Faction.HIVER, game.world.zoneType,
                        tile.x, tile.y, random, null);
                young.id = id;
                young.name = dam.name + " offspring";
                house(game.world, young, tile);
                AnimalPopulationApi.attachAnimalProvenance(young, game.world, home.room, "born in the freehold pen", random);
                game.world.npcs.add(young);
                game.world.playerAnimals.put(id, new Custody(home.owner, home.room, "Born at camp",
                        game.worldTurn + MATURITY, sex(id), "", 0, dam.id + " + " + home.sire));
                game.logEvent("An offspring was born in your Animal Pen.");
            }
            game.world.playerAnimals.put(dam.id, home.pregnancy("", 0));
        }
    }

    static String status(GamePanel game, NpcEntity animal) {
        Custody custody = game.world == null ? null : game.world.playerAnimals.get(animal.id);
        if (custody == null) return "";
        return "Freehold animal. " + custody.source + " / " + (custody.female ? "female" : "male")
                + (custody.matureOn > game.worldTurn ? " / juvenile" : " / adult")
                + (custody.due > 0 ? " / offspring due in " + Math.max(0, custody.due - game.worldTurn) + " turns" : "")
                + " / pen occupancy " + occupied(game.world, custody.room) + "/" + CAPACITY + ".";
    }

    private static boolean sex(String id) {
        return (id.hashCode() & 1) == 0;
    }

    private static boolean safeToHandle(NpcEntity animal) {
        String state = animal.state == null ? "" : animal.state.toLowerCase(Locale.ROOT);
        return animal.hp > 0 && !state.matches(".*(hostile|attack|fight|locked|restrain|caged|wounded|panic).*")
                && (animal.combatTargetId == null || animal.combatTargetId.isBlank());
    }

    private static BaseObject pen(GamePanel game) {
        if (game.active == null || !game.baseClaimed || game.claimedRoomId < 0
                || game.world.roomFaction(game.claimedRoomId) != Faction.HIVER
                || !RoomOwnershipAuthority.hasAuthoritativePlayerClaim(game, game.claimedRoomId)) return null;
        return game.baseObjects.stream().filter(b -> ENCLOSURE.equals(b.name) && !b.underConstruction
                && !FactionPhysicalConstructionAuthority.isFactionManaged(b)
                && game.world.roomIdAt(b.x, b.y) == game.claimedRoomId).findFirst().orElse(null);
    }

    private static Point openPenTile(GamePanel game, int room) {
        BaseObject pen = pen(game);
        if (pen == null) return null;
        for (int x = pen.x - 2; x <= pen.x + 2; x++) for (int y = pen.y - 2; y <= pen.y + 2; y++) {
            if (Math.abs(x - pen.x) + Math.abs(y - pen.y) > 2 || !game.world.inBounds(x, y)
                    || !game.world.walkable(x, y) || game.world.roomIdAt(x, y) != room
                    || game.world.npcAt(x, y) != null || game.world.mapObjectAt(x, y) != null
                    || game.baseObjectAt(x, y) != null || (game.playerX == x && game.playerY == y)) continue;
            return new Point(x, y);
        }
        return null;
    }

    private static int occupied(World world, int room) {
        int count = 0;
        for (var entry : world.playerAnimals.entrySet()) if (entry.getValue().room == room) {
            NpcEntity animal = world.npcById(entry.getKey());
            if (animal != null && animal.hp > 0) count += entry.getValue().due > 0 ? 2 : 1;
        }
        return count;
    }

    private static void house(World world, NpcEntity animal, Point tile) {
        animal.moveTo(tile.x, tile.y);
        animal.homeX = tile.x; animal.homeY = tile.y; animal.state = "Penned";
        animal.faction = Faction.HIVER; animal.companionOf = "";
        world.dirtyVisionRevision++;
    }

    static void write(World world, Properties save) {
        List<String> records = new ArrayList<>();
        world.playerAnimals.forEach((id, c) -> records.add(String.join("|", NpcEntity.enc(id), NpcEntity.enc(c.owner),
                Integer.toString(c.room), NpcEntity.enc(c.source), Long.toString(c.matureOn), Boolean.toString(c.female),
                NpcEntity.enc(c.sire), Long.toString(c.due), NpcEntity.enc(c.parentage))));
        save.setProperty(SAVE_KEY, Persistence.encList(records));
    }

    static void read(World world, Properties save) {
        world.playerAnimals.clear();
        for (String line : Persistence.decList(save.getProperty(SAVE_KEY, ""))) {
            String[] f = line.split("\\|", -1);
            if (f.length != 9) throw new IllegalStateException("Invalid saved animal custody record");
            String id = NpcEntity.dec(f[0]), owner = NpcEntity.dec(f[1]);
            NpcEntity animal = world.npcById(id);
            if (animal == null || !animal.isAnimalActor() || owner.isBlank() || world.playerAnimals.containsKey(id))
                throw new IllegalStateException("Invalid saved animal identity");
            world.playerAnimals.put(id, new Custody(owner, Integer.parseInt(f[2]), NpcEntity.dec(f[3]), Long.parseLong(f[4]),
                    Boolean.parseBoolean(f[5]), NpcEntity.dec(f[6]), Long.parseLong(f[7]), NpcEntity.dec(f[8])));
        }
    }
}
