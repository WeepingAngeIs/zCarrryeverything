package dev.anya.carryeverything.house;

import dev.anya.carryeverything.CarryConfig;
import dev.anya.carryeverything.block.AssemblyCustodyService;
import dev.anya.carryeverything.block.BlockCarryService;
import dev.anya.carryeverything.block.BlockMoveSnapshots;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** A deterministic bounded suggestion. Claims never manufacture placement provenance. */
public final class HouseSelection {
    private record Draft(BlockPos seed, Direction face, List<BlockPos> selected,
                         AssemblyCustodyService.CandidateView candidate, int expires) { }
    private static final Map<MinecraftServer, Map<UUID, Draft>> DRAFTS = new WeakHashMap<>();
    private static final Comparator<BlockPos> ORDER = Comparator.comparingInt((BlockPos p)->p.getY())
            .thenComparingInt(p->p.getZ()).thenComparingInt(p->p.getX());
    private HouseSelection() { }

    public static Optional<AssemblyCustodyService.CandidateView> candidate(ServerPlayer player) {
        Draft draft = drafts(player.server).get(player.getUUID());
        return draft == null || draft.expires < player.server.getTickCount()
                ? Optional.empty() : Optional.of(draft.candidate);
    }
    public static List<BlockPos> selected(ServerPlayer player) {
        Draft draft = drafts(player.server).get(player.getUUID());
        return candidate(player).isEmpty() || draft == null ? List.of() : draft.selected;
    }
    public static Optional<BlockHitResult> lookedBlock(ServerPlayer player) {
        double reach = player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE);
        var eye = player.getEyePosition();
        BlockHitResult hit = player.level().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(reach)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK && player.canInteractWithBlock(hit.getBlockPos(), 0)
                ? Optional.of(hit) : Optional.empty();
    }

    public static BlockCarryService.Result scan(ServerPlayer player) {
        clear(player);
        if (!CarryConfig.HOUSES.get()) return BlockCarryService.Result.no("The walking-house prototype is disabled by the server.");
        var hit = lookedBlock(player);
        if (hit.isEmpty()) return BlockCarryService.Result.no("Look at a block within normal reach, then use /carry house scan.");
        ServerLevel level = player.serverLevel();
        BlockPos seed = hit.get().getBlockPos().immutable();
        int cap = Math.min(64, CarryConfig.HOUSE_CAP.get());
        int axis = CarryConfig.HOUSE_AXIS.get();
        var queue = new ArrayDeque<BlockPos>();
        Set<BlockPos> seen = new LinkedHashSet<>();
        List<BlockPos> selected = new ArrayList<>();
        queue.add(seed);
        int inspected = 0;
        while (!queue.isEmpty()) {
            BlockPos pos = queue.removeFirst();
            if (!seen.add(pos)) continue;
            if (++inspected > cap * 7 + 6) return stopped(pos, "the bounded scan budget was exceeded");
            if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos))
                return stopped(pos, "an unloaded or out-of-bounds position was reached");
            if (level.getBlockState(pos).isAir()) continue;
            String denial = sourceDenial(player, pos);
            if (denial != null) return stopped(pos, denial);
            selected.add(pos.immutable());
            if (selected.size() > cap || !fits(selected, axis)) return stopped(pos, "the configured count or size cap was exceeded");
            // Fixed direction order and bounded frontier; no asynchronous service or heuristic ownership guess.
            for (Direction direction : Direction.values()) {
                BlockPos neighbour = pos.relative(direction);
                if (!seen.contains(neighbour)) queue.addLast(neighbour);
            }
            if (queue.size() > cap * 6 + 6) return stopped(pos, "the bounded frontier was exceeded");
        }
        return prepare(player, seed, hit.get().getDirection(), selected, "Suggested connected house");
    }

    public static BlockCarryService.Result bounds(ServerPlayer player, BlockPos first, BlockPos second) {
        clear(player);
        if (!CarryConfig.HOUSES.get()) return BlockCarryService.Result.no("The walking-house prototype is disabled by the server.");
        BlockPos low = new BlockPos(Math.min(first.getX(), second.getX()), Math.min(first.getY(), second.getY()), Math.min(first.getZ(), second.getZ()));
        BlockPos high = new BlockPos(Math.max(first.getX(), second.getX()), Math.max(first.getY(), second.getY()), Math.max(first.getZ(), second.getZ()));
        int axis = CarryConfig.HOUSE_AXIS.get();
        if ((long)high.getX()-low.getX()+1 > axis || (long)high.getY()-low.getY()+1 > axis || (long)high.getZ()-low.getZ()+1 > axis)
            return BlockCarryService.Result.no("The manual boundary exceeds the configured size cap.");
        var hit = lookedBlock(player);
        if (hit.isEmpty() || !inside(hit.get().getBlockPos(), low, high))
            return BlockCarryService.Result.no("Look at a selected block within normal reach before setting the manual boundary.");
        List<BlockPos> selected = new ArrayList<>();
        for (BlockPos mutable : BlockPos.betweenClosed(low, high)) {
            BlockPos pos = mutable.immutable();
            if (!player.serverLevel().hasChunkAt(pos)) return stopped(pos, "an unloaded chunk was reached");
            if (player.level().getBlockState(pos).isAir()) continue;
            String denial = sourceDenial(player, pos);
            if (denial != null) return stopped(pos, denial);
            selected.add(pos);
            if (selected.size() > Math.min(64, CarryConfig.HOUSE_CAP.get())) return stopped(pos, "the configured block cap was exceeded");
        }
        return prepare(player, hit.get().getBlockPos(), hit.get().getDirection(), selected, "Manual house boundary");
    }

    public static BlockCarryService.Result edit(ServerPlayer player, BlockPos position, boolean include) {
        Draft draft = drafts(player.server).get(player.getUUID());
        if (draft == null || candidate(player).isEmpty()) return BlockCarryService.Result.no("Scan or select a current candidate first.");
        var next = new LinkedHashSet<>(draft.selected);
        BlockPos pos = position.immutable();
        if (include) {
            String denial = sourceDenial(player, pos);
            if (denial != null) return stopped(pos, denial);
            next.add(pos);
        } else {
            if (pos.equals(draft.seed)) return BlockCarryService.Result.no("Keep the selected seed; choose a new seed or manual boundary to remove it.");
            next.remove(pos);
        }
        return prepare(player, draft.seed, draft.face, List.copyOf(next), "Corrected house boundary");
    }

    private static BlockCarryService.Result prepare(ServerPlayer player, BlockPos seed, Direction face,
                                                     List<BlockPos> cells, String label) {
        if (cells.isEmpty() || cells.size() > Math.min(64, CarryConfig.HOUSE_CAP.get()) || !fits(cells, CarryConfig.HOUSE_AXIS.get()))
            return BlockCarryService.Result.no("The candidate is empty or exceeds the configured bounds.");
        if (!connected(seed, Set.copyOf(cells))) return BlockCarryService.Result.no("The selected blocks must remain one connected component containing the seed.");
        var ordered = cells.stream().map(BlockPos::immutable).sorted(ORDER).toList();
        var preparation = AssemblyCustodyService.prepare(player, seed, face, ordered);
        if (!preparation.result().success() || preparation.candidate().isEmpty()) return preparation.result();
        var candidate = preparation.candidate().get();
        drafts(player.server).put(player.getUUID(), new Draft(seed.immutable(), face, ordered, candidate, player.server.getTickCount()+CarryConfig.HOUSE_PREVIEW_TICKS.get()));
        show(player);
        String message = label + ": " + candidate.blockCount() + " blocks, " + candidate.size().toShortString()
                + "; verified placement and source claim; estimated lift " + candidate.estimatedPickupTicks() + " ticks"
                + (candidate.containsSpawner() ? "; Creative-only spawner included" : "") + ". Preview, correct, then confirm.";
        player.displayClientMessage(Component.literal(message), false);
        String command = "/carry house confirm " + candidate.candidateId();
        player.displayClientMessage(Component.literal("[Confirm this candidate]").withStyle(s -> s.withColor(0x66DDCC)
                .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, command))), false);
        return BlockCarryService.Result.ok("Candidate " + candidate.candidateId() + ". /carry house include|exclude <position> or /carry house bounds <from> <to> to correct it.");
    }

    public static String sourceDenial(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        if (!level.hasChunkAt(pos) || level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos)) return "the cell is not in the loaded permitted world";
        // The final preparation repeats this with the actual identified face.
        return BlockMoveSnapshots.sourceDenial(player,level,pos,Direction.UP);
    }
    private static BlockCarryService.Result stopped(BlockPos pos, String reason) {
        return BlockCarryService.Result.no("House scan stopped at " + pos.toShortString() + ": " + reason
                + ". Correct the boundary or use /carry house bounds; protections and provenance still apply to every selected block.");
    }
    private static boolean inside(BlockPos pos, BlockPos low, BlockPos high) {
        return pos.getX()>=low.getX() && pos.getX()<=high.getX() && pos.getY()>=low.getY() && pos.getY()<=high.getY() && pos.getZ()>=low.getZ() && pos.getZ()<=high.getZ();
    }
    private static boolean fits(List<BlockPos> cells, int maxAxis) {
        if (cells.isEmpty()) return false;
        int minX=Integer.MAX_VALUE,minY=minX,minZ=minX,maxX=Integer.MIN_VALUE,maxY=maxX,maxZ=maxX;
        for(BlockPos p:cells){minX=Math.min(minX,p.getX());minY=Math.min(minY,p.getY());minZ=Math.min(minZ,p.getZ());maxX=Math.max(maxX,p.getX());maxY=Math.max(maxY,p.getY());maxZ=Math.max(maxZ,p.getZ());}
        return (long)maxX-minX+1<=maxAxis && (long)maxY-minY+1<=maxAxis && (long)maxZ-minZ+1<=maxAxis;
    }
    private static boolean connected(BlockPos seed, Set<BlockPos> cells) {
        if (!cells.contains(seed)) return false;
        var seen = new LinkedHashSet<BlockPos>(); var queue = new ArrayDeque<BlockPos>(); queue.add(seed);
        while (!queue.isEmpty()) { BlockPos p=queue.removeFirst(); if(!seen.add(p))continue;
            for(Direction d:Direction.values()){BlockPos n=p.relative(d);if(cells.contains(n)&&!seen.contains(n))queue.addLast(n);} }
        return seen.size()==cells.size();
    }
    public static void show(ServerPlayer player) {
        Draft draft = drafts(player.server).get(player.getUUID()); if (draft==null || candidate(player).isEmpty()) return;
        for (BlockPos p : draft.selected) for (int corner=0; corner<8; corner++)
            player.serverLevel().sendParticles(player, ParticleTypes.END_ROD, true,
                    p.getX()+((corner&1)==0?0.02:0.98),p.getY()+((corner&2)==0?0.02:0.98),p.getZ()+((corner&4)==0?0.02:0.98),1,0,0,0,0);
    }
    public static void tick(MinecraftServer server) {
        var drafts = drafts(server); drafts.entrySet().removeIf(e -> e.getValue().expires < server.getTickCount());
        if(server.getTickCount()%40==0)for(ServerPlayer p:server.getPlayerList().getPlayers())if(drafts.containsKey(p.getUUID()))show(p);
    }
    public static void clear(ServerPlayer player) { drafts(player.server).remove(player.getUUID()); }
    public static void forget(MinecraftServer server) { DRAFTS.remove(server); }
    private static Map<UUID, Draft> drafts(MinecraftServer server) { return DRAFTS.computeIfAbsent(server, s -> new HashMap<>()); }
}
