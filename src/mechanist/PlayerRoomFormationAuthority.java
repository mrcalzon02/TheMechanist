package mechanist;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayDeque;
import java.util.HashSet;

/** Turns safe excavated or built space into an ordinary claimable room. */
final class PlayerRoomFormationAuthority {
    private static final int MIN_SIDE = 3, MAX_SIDE = 8;
    private static final int[][] CARDINAL = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};
    private PlayerRoomFormationAuthority() { }

    static boolean rockTarget(GamePanel game, int x, int y) {
        World world = game.world;
        if (world == null || x < 1 || y < 1 || x >= world.w - 1 || y >= world.h - 1
                || world.tiles[x][y] != '#' || world.roomIdAt(x, y) >= 0
                || world.mapObjectAt(x, y) != null || game.baseObjectAt(x, y) != null) return false;
        for (Rectangle room : world.rooms) {
            Rectangle protectedShell = new Rectangle(room);
            protectedShell.grow(1, 1);
            if (protectedShell.contains(x, y)) return false;
        }
        if (world.buildingSites != null) for (var site : world.buildingSites)
            if (site.footprint().contains(x, y)) return false;
        return true;
    }

    static String excavate(GamePanel game, int x, int y) {
        if (game.active == null || !rockTarget(game, x, y)) return "Select unclaimed solid rock outside a room or building shell.";
        if (Math.abs(game.playerX - x) + Math.abs(game.playerY - y) != 1) return "Stand next to the rock to excavate it.";
        boolean tool = game.inventory.stream().anyMatch(item -> ItemQuality.namesMatch(item, "Tool bundle")
                || ItemQuality.namesMatch(item, "Munitorum Shovel"));
        if (!tool) return "Carry a tool bundle or a shovel to excavate.";
        if (game.fatigue >= 65) return "Rest before doing more excavation.";
        World world = game.world;
        world.tiles[x][y] = '.';
        world.compiledTileDescriptors = null;
        world.dirtyVisionRevision++;
        world.dirtyLightRevision++;
        if (StructuredZoneGridRuntime.worldHasStructuredGrid(world)) StructuredZoneGridRuntime.rebuildGridForWorld(world);
        game.fatigue = Math.min(GamePanel.MAX_FOOD_WATER, game.fatigue + 2);
        game.advanceTurn("excavates one tile at " + x + "," + y + ".");
        return null;
    }

    static RoomOwnershipAuthority.Result survey(GamePanel game) {
        if (game.active == null || game.baseClaimed)
            return blocked("Survey an enclosure with a living character and no other local room claim.");
        World world = game.world;
        Point start = new Point(game.playerX, game.playerY);
        Rectangle bounds = new Rectangle(start.x, start.y, 1, 1);
        ArrayDeque<Point> open = new ArrayDeque<>();
        HashSet<Point> visited = new HashSet<>();
        if (!interior(world, start.x, start.y)) return blocked("Stand on an unclaimed clear floor inside the enclosure.");
        visited.add(start); open.add(start);
        while (!open.isEmpty()) {
            Point point = open.removeFirst();
            bounds.add(new Rectangle(point.x, point.y, 1, 1));
            if (bounds.width > MAX_SIDE || bounds.height > MAX_SIDE)
                return blocked("Enclose a rectangular interior from 3 by 3 to 8 by 8 tiles before surveying.");
            for (int[] d : CARDINAL) {
                Point next = new Point(point.x + d[0], point.y + d[1]);
                if (interior(world, next.x, next.y) && visited.add(next)) {
                    if (visited.size() > MAX_SIDE * MAX_SIDE) return blocked("Open space is too large to survey as one room.");
                    open.addLast(next);
                }
            }
        }
        if (bounds.width < MIN_SIDE || bounds.height < MIN_SIDE || visited.size() != bounds.width * bounds.height)
            return blocked("The interior must be a clear rectangle at least 3 by 3 tiles.");
        Rectangle shell = new Rectangle(bounds); shell.grow(1, 1);
        if (!world.inBounds(shell.x, shell.y) || !world.inBounds(shell.x + shell.width - 1, shell.y + shell.height - 1))
            return blocked("The enclosure cannot use the map edge as a wall.");
        if (world.buildingSites != null && world.buildingSites.stream().anyMatch(site -> site.footprint().intersects(shell)))
            return blocked("This enclosure intersects an existing building reservation.");
        boolean door = false;
        for (int x = shell.x; x < shell.x + shell.width; x++) for (int y = shell.y; y < shell.y + shell.height; y++) {
            if (world.roomIdAt(x, y) >= 0) return blocked("This enclosure overlaps an existing room.");
            if (bounds.contains(x, y)) {
                if (world.npcAt(x, y) != null || world.mapObjectAt(x, y) != null || game.baseObjectAt(x, y) != null)
                    return blocked("Clear the interior of occupants and fixtures before surveying.");
                continue;
            }
            BaseObject wall = game.baseObjectAt(x, y);
            char tile = world.tiles[x][y];
            if (game.isDoorTile(tile)) {
                if (bounds.x <= x && x < bounds.x + bounds.width) {
                    door |= world.walkable(x, y + (y < bounds.y ? -1 : 1));
                } else if (bounds.y <= y && y < bounds.y + bounds.height) {
                    door |= world.walkable(x + (x < bounds.x ? -1 : 1), y);
                }
            } else if (!TileDataCompilationAuthority.isWallGlyph(tile)
                    && (wall == null || wall.underConstruction || !"Reinforced Wall Panel".equals(wall.name))) {
                return blocked("Close every edge with rock or completed walls, leaving a doorway.");
            }
        }
        if (!door) return blocked("Build a door on a side of the enclosure before surveying.");
        RuntimeRoomGeometryAuthority.append(world, bounds,
                new RoomProfile("Player enclosure", "A surveyed room built into unclaimed space.", 0,
                        Faction.NONE, new String[0], new char[0]), Faction.NONE, false);
        return RoomOwnershipAuthority.claimCurrentRoom(game);
    }

    private static boolean interior(World world, int x, int y) {
        return world.inBounds(x, y) && world.roomIdAt(x, y) < 0 && world.tiles[x][y] == '.' && world.walkable(x, y);
    }

    private static RoomOwnershipAuthority.Result blocked(String message) {
        return new RoomOwnershipAuthority.Result(false, message, null);
    }
}
