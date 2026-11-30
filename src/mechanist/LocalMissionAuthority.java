package mechanist;

import java.awt.Point;
import java.util.ArrayDeque;
import java.util.HashSet;

/** Places reachable recovery jobs and bounty targets in the issuing representative's district. */
final class LocalMissionAuthority {
    private LocalMissionAuthority() { }

    static String accept(GamePanel game, NpcEntity clerk, String type) {
        if (!"FETCH".equals(type) && !"BOUNTY".equals(type)) return "Unknown mission type.";
        if (clerk.faction == null || clerk.faction == Faction.NONE) return "This representative has no issuing faction.";
        if (FactionMarketContractAuthority.activeForRepresentative(game, clerk) != null)
            return "Finish the active work for this faction before requesting another mission.";
        Point location = findLocation(game);
        if (location == null) return "No reachable objective site is available here.";
        FactionContract contract = FactionContract.create(type, clerk.faction, game.atlas, game.world,
                game.rng, game.factionStanding.getOrDefault(clerk.faction, 0));
        contract.targetZoneKey = PlayerCampStateAuthority.key(game.world);
        String coordinates = location.x + "," + location.y;
        if ("FETCH".equals(type)) {
            contract.description = "Retrieve the sealed parcel at " + coordinates + " and return it to the faction representative.";
            game.world.mapObjects.add(MapObjectState.contractObject(location.x, location.y, contract.targetEntityId,
                    contract.requiredTurnInItem, clerk.faction, game.world.zoneType));
        } else {
            Faction rival = FactionIdentityAuthority.sameFamily(clerk.faction, Faction.BANDIT) ? Faction.SCAVENGER : Faction.BANDIT;
            NpcEntity fugitive = NpcEntity.create(rival, game.world.zoneType, location.x, location.y, game.rng);
            fugitive.id = contract.targetEntityId;
            fugitive.name = contract.targetName;
            fugitive.role = "Wanted fugitive";
            fugitive.state = "Hostile";
            game.world.npcs.add(fugitive);
            contract.description = "Find " + fugitive.name + ", last seen at " + coordinates
                    + ", and return their identity chip to the faction representative.";
        }
        contract.spawned = true;
        game.factionContracts.add(contract);
        game.world.dirtyVisionRevision++;
        game.logEvent(contract.displayType() + " accepted. " + contract.description + " Reward " + contract.payout + " script.");
        return null;
    }

    static void dropBountyProof(GamePanel game, NpcEntity target) {
        String world = PlayerCampStateAuthority.key(game.world);
        for (FactionContract contract : game.factionContracts) {
            if (contract.completed || !contract.spawned || !"BOUNTY".equals(contract.type)
                    || !target.id.equals(contract.targetEntityId) || !world.equals(contract.targetZoneKey)) continue;
            String proofId = target.id + "-proof";
            if (game.world.mapObjects.stream().anyMatch(object -> proofId.equals(object.id))) return;
            int x = target.x, y = target.y;
            if (game.world.mapObjectAt(x, y) != null) {
                for (int[] d : CARDINAL) {
                    int nx = x + d[0], ny = y + d[1];
                    if (!game.world.inBounds(nx, ny) || !game.world.walkable(nx, ny)
                            || game.world.mapObjectAt(nx, ny) != null) continue;
                    x = nx; y = ny; break;
                }
            }
            MapObjectState proof = MapObjectState.contractObject(x, y, proofId, contract.requiredTurnInItem,
                    contract.faction, game.world.zoneType);
            proof.label = "Bounty identity chip";
            game.world.mapObjects.add(proof);
            game.logEvent("Bounty proof dropped at " + x + "," + y + ".");
            return;
        }
    }

    private static final int[][] CARDINAL = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

    private static Point findLocation(GamePanel game) {
        Point start = new Point(game.playerX, game.playerY);
        var search = new ArrayDeque<Point>();
        var visited = new HashSet<Point>();
        search.add(start); visited.add(start);
        while (!search.isEmpty()) {
            Point point = search.removeFirst();
            if (Math.abs(point.x - start.x) + Math.abs(point.y - start.y) >= 6
                    && game.world.mapObjectAt(point.x, point.y) == null) return point;
            for (int[] d : CARDINAL) {
                Point next = new Point(point.x + d[0], point.y + d[1]);
                if (Math.abs(next.x - start.x) + Math.abs(next.y - start.y) > 8 || visited.contains(next)
                        || !MovementPlanningAuthority.canEnter(game, next.x, next.y)
                        || !DeveloperBattleMapAuthority.step(game.world, point.x, point.y, next.x, next.y)) continue;
                visited.add(next); search.addLast(next);
            }
        }
        return null;
    }
}
