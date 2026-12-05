package io.github.jojo534765.autobuilder.navigation;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Conservative local-world path finder.
 *
 * It searches only already-loaded, two-block-high walking positions with a
 * solid floor. It deliberately does not path through liquids, caves without
 * floors, unloaded chunks, or unknown terrain.
 */
public final class LocalNavigator {
    private static final int MAX_NODES = 12_000;
    private static final int HORIZONTAL_LIMIT = 48;
    private static final int[] STEP_HEIGHTS = {0, 1, -1, -2};
    private static final Direction[] DIRECTIONS = {
            Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST
    };

    private LocalNavigator() {
    }

    public static List<BlockPos> findPath(ClientLevel level, BlockPos start, BlockPos target) {
        if (level == null || start == null || target == null) {
            return null;
        }

        PriorityQueue<Node> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        Map<Long, Node> visited = new HashMap<>();
        Node root = new Node(start, null, 0.0, heuristic(start, target));
        open.add(root);
        visited.put(start.asLong(), root);

        int expanded = 0;
        while (!open.isEmpty() && expanded < MAX_NODES) {
            Node current = open.poll();
            expanded++;

            if (isAdjacentGoal(current.pos, target) && isStandable(level, current.pos)) {
                return reconstruct(current);
            }

            for (Direction direction : DIRECTIONS) {
                for (int dy : STEP_HEIGHTS) {
                    BlockPos next = current.pos.relative(direction).offset(0, dy, 0);
                    if (!withinSearchBounds(start, target, next) || !isStandable(level, next)) {
                        continue;
                    }
                    if (dy < 0 && !fallPathIsClear(level, current.pos, direction, dy)) {
                        continue;
                    }

                    double stepCost = 1.0 + Math.abs(dy) * 1.8;
                    double tentative = current.g + stepCost;
                    Node old = visited.get(next.asLong());
                    if (old == null || tentative < old.g) {
                        Node node = new Node(next, current, tentative, heuristic(next, target));
                        visited.put(next.asLong(), node);
                        open.add(node);
                    }
                }
            }
        }

        return null;
    }

    private static boolean withinSearchBounds(BlockPos start, BlockPos target, BlockPos next) {
        return Math.abs(next.getX() - start.getX()) <= HORIZONTAL_LIMIT
                && Math.abs(next.getZ() - start.getZ()) <= HORIZONTAL_LIMIT
                && Math.abs(next.getY() - start.getY()) <= 12
                && Math.abs(next.getX() - target.getX()) <= HORIZONTAL_LIMIT
                && Math.abs(next.getZ() - target.getZ()) <= HORIZONTAL_LIMIT;
    }

    private static boolean isAdjacentGoal(BlockPos feet, BlockPos target) {
        int dx = Math.abs(feet.getX() - target.getX());
        int dz = Math.abs(feet.getZ() - target.getZ());
        return dx + dz == 1 && Math.abs(feet.getY() - target.getY()) <= 1;
    }

    private static boolean isStandable(ClientLevel level, BlockPos feet) {
        BlockPos head = feet.above();
        BlockPos floor = feet.below();

        if (!loadedAndInBounds(level, feet)
                || !loadedAndInBounds(level, head)
                || !loadedAndInBounds(level, floor)) {
            return false;
        }

        BlockState feetState = level.getBlockState(feet);
        BlockState headState = level.getBlockState(head);
        BlockState floorState = level.getBlockState(floor);

        if (!feetState.getFluidState().isEmpty() || !headState.getFluidState().isEmpty()) {
            return false;
        }

        return feetState.getCollisionShape(level, feet).isEmpty()
                && headState.getCollisionShape(level, head).isEmpty()
                && !floorState.getCollisionShape(level, floor).isEmpty();
    }

    private static boolean loadedAndInBounds(ClientLevel level, BlockPos pos) {
        return level.isInWorldBounds(pos) && level.hasChunkAt(pos);
    }

    private static boolean fallPathIsClear(ClientLevel level, BlockPos from, Direction direction, int dy) {
        for (int step = -1; step >= dy; step--) {
            BlockPos pos = from.relative(direction).offset(0, step, 0);
            if (!loadedAndInBounds(level, pos)
                    || !level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static double heuristic(BlockPos from, BlockPos target) {
        int horizontal = Math.abs(from.getX() - target.getX())
                + Math.abs(from.getZ() - target.getZ());
        int vertical = Math.abs(from.getY() - target.getY());
        return Math.max(0, horizontal - 1) + vertical * 1.7;
    }

    private static List<BlockPos> reconstruct(Node goal) {
        ArrayDeque<BlockPos> path = new ArrayDeque<>();
        Node current = goal;
        while (current.parent != null) {
            path.addFirst(current.pos);
            current = current.parent;
        }
        return new ArrayList<>(path);
    }

    private static final class Node {
        private final BlockPos pos;
        private final Node parent;
        private final double g;
        private final double f;

        private Node(BlockPos pos, Node parent, double g, double heuristic) {
            this.pos = pos;
            this.parent = parent;
            this.g = g;
            this.f = g + heuristic;
        }
    }
}
