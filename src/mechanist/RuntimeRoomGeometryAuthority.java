package mechanist;

import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.Properties;

/** Persists rooms added after generation before applying saved ownership and occupants. */
final class RuntimeRoomGeometryAuthority {
    private static final String KEY = "world.runtimeRooms.v1";
    private RuntimeRoomGeometryAuthority() { }

    static void append(World world, Rectangle bounds, RoomProfile profile, Faction owner, boolean special) {
        int id = world.rooms.size();
        world.rooms.add(new Rectangle(bounds));
        world.roomProfiles.add(profile);
        world.roomFactions.add(owner);
        world.roomSpecials.add(special);
        for (int x = bounds.x; x < bounds.x + bounds.width; x++)
            for (int y = bounds.y; y < bounds.y + bounds.height; y++) world.roomIds[x][y] = id;
        world.runtimeRoomIds.add(id);
    }

    static void write(World world, Properties properties) {
        var records = new ArrayList<String>();
        for (int id : world.runtimeRoomIds) {
            Rectangle r = world.rooms.get(id);
            RoomProfile p = world.roomProfiles.get(id);
            records.add(String.join("|", Integer.toString(id), Integer.toString(r.x), Integer.toString(r.y),
                    Integer.toString(r.width), Integer.toString(r.height), NpcEntity.enc(p.name), NpcEntity.enc(p.descriptor),
                    NpcEntity.enc(p.featureText), NpcEntity.enc(p.declaredPurposeId), Integer.toString(p.scavengeChance),
                    p.faction.name(), NpcEntity.enc(Persistence.encList(java.util.Arrays.asList(p.loot))),
                    NpcEntity.enc(new String(p.contents)), Boolean.toString(p.hasRoof), Boolean.toString(p.roofExplicit),
                    Boolean.toString(world.roomSpecials.get(id))));
        }
        properties.setProperty(KEY, Persistence.encList(records));
    }

    static void read(World world, Properties properties) {
        if (!properties.containsKey(KEY)) return;
        for (int i = world.runtimeRoomIds.size() - 1; i >= 0; i--) {
            int id = world.runtimeRoomIds.get(i);
            if (id != world.rooms.size() - 1) throw new IllegalStateException("Runtime room order changed");
            Rectangle rect = world.rooms.remove(id);
            world.roomProfiles.remove(id); world.roomFactions.remove(id); world.roomSpecials.remove(id);
            for (int x = rect.x; x < rect.x + rect.width; x++) for (int y = rect.y; y < rect.y + rect.height; y++)
                if (world.roomIds[x][y] == id) world.roomIds[x][y] = -1;
        }
        world.runtimeRoomIds.clear();
        for (String record : Persistence.decList(properties.getProperty(KEY))) {
            String[] f = record.split("\\|", -1);
            if (f.length != 16 || Integer.parseInt(f[0]) != world.rooms.size())
                throw new IllegalStateException("Saved runtime room does not match the generated floor");
            Rectangle r = new Rectangle(Integer.parseInt(f[1]), Integer.parseInt(f[2]),
                    Integer.parseInt(f[3]), Integer.parseInt(f[4]));
            if (r.width <= 0 || r.height <= 0 || !world.inBounds(r.x, r.y)
                    || r.width > world.w - r.x || r.height > world.h - r.y)
                throw new IllegalStateException("Saved runtime room lies outside the floor");
            for (int x = r.x; x < r.x + r.width; x++) for (int y = r.y; y < r.y + r.height; y++)
                if (world.roomIdAt(x, y) >= 0) throw new IllegalStateException("Saved runtime room overlaps existing room");
            Faction faction = Faction.valueOf(f[10]);
            RoomProfile p = new RoomProfile(NpcEntity.dec(f[5]), NpcEntity.dec(f[6]), Integer.parseInt(f[9]), faction,
                    Persistence.decList(NpcEntity.dec(f[11])).toArray(String[]::new), NpcEntity.dec(f[12]).toCharArray());
            p.featureText = NpcEntity.dec(f[7]); p.declaredPurposeId = NpcEntity.dec(f[8]);
            p.hasRoof = Boolean.parseBoolean(f[13]); p.roofExplicit = Boolean.parseBoolean(f[14]);
            append(world, r, p, faction, Boolean.parseBoolean(f[15]));
        }
    }
}
