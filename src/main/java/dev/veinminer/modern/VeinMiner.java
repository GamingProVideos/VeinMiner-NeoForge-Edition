package dev.veinminer.modern;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.block.BreakBlockEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

@Mod(VeinMiner.ID)
public final class VeinMiner {
    public static final String ID = "veinminer";
    enum Activation { DISABLE, AUTO, SNEAK, NO_SNEAK }
    enum Category { PICKAXE, AXE, SHOVEL, HOE, SHEARS, HAND }
    private static final Map<Category, ModConfigSpec.ConfigValue<String>> BLOCKS = new EnumMap<>(Category.class);
    private static final Map<Category, ModConfigSpec.ConfigValue<String>> TOOLS = new EnumMap<>(Category.class);
    private static final ModConfigSpec.ConfigValue<String> EQUAL;
    private static final Map<Category, ModConfigSpec.BooleanValue> CATEGORY_ENABLED = new EnumMap<>(Category.class);
    private final Map<ServerPlayer, Activation> modes = new WeakHashMap<>();
    private final Map<ServerPlayer, Boolean> keys = new WeakHashMap<>();
    private final Map<ServerPlayer, Set<Category>> disabled = new WeakHashMap<>();
    private static final ModConfigSpec SPEC;
    private static final ModConfigSpec.EnumValue<Activation> MODE;
    private static final ModConfigSpec.IntValue LIMIT, RADIUS, PER_TICK, HUNGER_MODIFIER, MIN_FOOD;
    private static final ModConfigSpec.BooleanValue DIAGONAL, ALL_BLOCKS, ALL_TOOLS, KEEP_TOOL, ENABLED, STOP_WHEN_INACTIVE, REQUIRE_CORRECT_TOOL;
    static {
        var b = new ModConfigSpec.Builder();
        ENABLED = b.comment("Master server-side switch").define("enabled", true);
        MODE = b.comment("Default activation mode for clients without the hotkey channel").defineEnum("activation", Activation.SNEAK);
        LIMIT = b.comment("Maximum vein size, including the original block").defineInRange("maxBlocks", 800, 1, 32768);
        RADIUS = b.defineInRange("radius", 20, 1, 128);
        PER_TICK = b.defineInRange("blocksPerTick", 10, 1, 128);
        HUNGER_MODIFIER = b.comment("Additional exhaustion per extra block: each point adds 0.025").defineInRange("hungerModifier", 0, 0, 400);
        MIN_FOOD = b.comment("Stop extra mining below this food level; zero disables the check").defineInRange("minimumFood", 0, 0, 20);
        STOP_WHEN_INACTIVE = b.comment("Stop a running chain when the player stops activating VeinMiner").define("stopWhenInactive", false);
        REQUIRE_CORRECT_TOOL = b.comment("Require vanilla correct-tool-for-drops checks before extra mining").define("requireCorrectTool", false);
        DIAGONAL = b.define("diagonal", true);
        ALL_BLOCKS = b.define("allowAllBlocks", false);
        ALL_TOOLS = b.comment("Allow any held item or empty hands regardless of category tool lists").define("allowAllTools", false);
        KEEP_TOOL = b.comment("Stop before extra mining would consume the last point of durability").define("keepTool", true);
        EQUAL = b.comment("Semicolon-separated groups of comma-separated equivalent block IDs").define("equalBlocks", "minecraft:redstone_ore,minecraft:deepslate_redstone_ore;minecraft:diamond_ore,minecraft:deepslate_diamond_ore;minecraft:coal_ore,minecraft:deepslate_coal_ore;minecraft:iron_ore,minecraft:deepslate_iron_ore;minecraft:gold_ore,minecraft:deepslate_gold_ore;minecraft:copper_ore,minecraft:deepslate_copper_ore;minecraft:lapis_ore,minecraft:deepslate_lapis_ore;minecraft:emerald_ore,minecraft:deepslate_emerald_ore");
        b.push("categories");
        String[] blocks = {"#c:ores,minecraft:glowstone", "#minecraft:logs,#minecraft:leaves", "minecraft:dirt,minecraft:grass_block,minecraft:sand,minecraft:red_sand,minecraft:gravel,minecraft:clay", "", "#minecraft:leaves,minecraft:cobweb", ""};
        String[] tools = {"#minecraft:pickaxes", "#minecraft:axes", "#minecraft:shovels", "#minecraft:hoes", "minecraft:shears", ""};
        for (Category c : Category.values()) {
            b.push(c.name().toLowerCase(Locale.ROOT));
            CATEGORY_ENABLED.put(c,b.comment("Enable this tool category on the server").define("enabled",true));
            BLOCKS.put(c,b.comment("Comma-separated block IDs or #tags").define("blocklist",blocks[c.ordinal()]));
            TOOLS.put(c,b.comment("Comma-separated item IDs or #tags; hand uses an empty hand").define("toollist",tools[c.ordinal()]));
            b.pop();
        }
        b.pop();
        SPEC = b.build();
    }
    private final Map<ServerPlayer, Job> jobs = Collections.synchronizedMap(new WeakHashMap<>());
    private final ThreadLocal<Boolean> mining = ThreadLocal.withInitial(() -> false);

    public VeinMiner(ModContainer container, IEventBus modBus) {
        container.registerConfig(ModConfig.Type.SERVER, SPEC);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::onBreak);
        NeoForge.EVENT_BUS.addListener(this::onTick);
        NeoForge.EVENT_BUS.addListener(this::onLogout);
        NeoForge.EVENT_BUS.addListener(this::registerCommands);
        modBus.addListener(this::registerPayloads);
    }

    private void registerPayloads(RegisterPayloadHandlersEvent e) {
        e.registrar("1").optional().playToServer(KeyState.TYPE, KeyState.CODEC, (payload, ctx) -> {
            if (ctx.player() instanceof ServerPlayer p) keys.put(p,payload.down());
        });
    }
    private Activation mode(ServerPlayer p) {
        return modes.getOrDefault(p,keys.containsKey(p) ? Activation.AUTO : MODE.get());
    }
    private boolean active(ServerPlayer p) {
        if (!ENABLED.get()) return false;
        return switch (mode(p)) {
            case DISABLE -> false;
            case AUTO -> keys.getOrDefault(p,false);
            case SNEAK -> p.isShiftKeyDown();
            case NO_SNEAK -> !p.isShiftKeyDown();
        };
    }
    private static String normalize(String id) {
        String v=id.trim();
        boolean tag=v.startsWith("#");
        String raw=tag?v.substring(1):v;
        return (tag?"#":"")+(raw.contains(":")?raw:"minecraft:"+raw);
    }
    private static boolean matchesBlock(BlockState s,String entries) {
        String id=BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
        for (String token : entries.split(",")) {
            if (token.isBlank()) continue;
            String v=normalize(token);
            if (v.startsWith("#")) {
                var key=Identifier.tryParse(v.substring(1));
                if (key!=null && s.is(TagKey.create(Registries.BLOCK,key))) return true;
            } else if (id.equals(v)) return true;
        }
        return false;
    }
    private static boolean matchesTool(ItemStack s,String entries) {
        if (s.isEmpty()) return false;
        String id=BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
        for (String token : entries.split(",")) {
            if (token.isBlank()) continue;
            String v=normalize(token);
            if (v.startsWith("#")) {
                var key=Identifier.tryParse(v.substring(1));
                if (key!=null && s.is(TagKey.create(Registries.ITEM,key))) return true;
            } else if (id.equals(v)) return true;
        }
        return false;
    }
    private Category category(ServerPlayer p, BlockState s) {
        ItemStack tool=p.getMainHandItem();
        for (Category c:Category.values()) {
            if (!CATEGORY_ENABLED.get(c).get() || disabled.getOrDefault(p,Set.of()).contains(c)) continue;
            boolean toolMatch=c==Category.HAND ? tool.isEmpty() : matchesTool(tool,TOOLS.get(c).get());
            if ((toolMatch || ALL_TOOLS.get()) && allowed(s,c)) return c;
        }
        return null;
    }
    private boolean allowed(BlockState s, Category c) {
        return CATEGORY_ENABLED.get(c).get() && !s.isAir() && !s.hasBlockEntity() && (ALL_BLOCKS.get() || matchesBlock(s,BLOCKS.get(c).get()));
    }
    private boolean equivalent(Block a,BlockState b) {
        if (b.is(a)) return true;
        String id=BuiltInRegistries.BLOCK.getKey(a).toString();
        String other=BuiltInRegistries.BLOCK.getKey(b.getBlock()).toString();
        for (String group:EQUAL.get().split(";")) {
            var ids=java.util.Arrays.stream(group.split(",")).map(VeinMiner::normalize).toList();
            if (ids.contains(id) && ids.contains(other)) return true;
        }
        return false;
    }
    private boolean usable(ServerPlayer p, BlockState s, Category c) {
        ItemStack tool=p.getMainHandItem();
        return ALL_TOOLS.get() || (c==Category.HAND ? tool.isEmpty() : matchesTool(tool,TOOLS.get(c).get()));
    }
    private void registerCommands(RegisterCommandsEvent event) {
        var root=Commands.literal("veinminer").executes(ctx -> {
            var p=ctx.getSource().getPlayerOrException();
            ctx.getSource().sendSuccess(()->Component.literal("VeinMiner mode: "+mode(p).name().toLowerCase(Locale.ROOT)),false); return 1;
        });
        for (String alias:List.of("mode","enable")) {
            var node=Commands.literal(alias);
            for (Activation mode:Activation.values()) node.then(Commands.literal(mode.name().toLowerCase(Locale.ROOT)).executes(ctx -> {
                var p=ctx.getSource().getPlayerOrException(); modes.put(p,mode); jobs.remove(p);
                ctx.getSource().sendSuccess(()->Component.literal("VeinMiner mode: "+mode.name().toLowerCase(Locale.ROOT)),false); return 1;
            }));
            root.then(node);
        }
        var toggle=Commands.literal("toggle");
        for (Category c:Category.values()) toggle.then(Commands.literal(c.name().toLowerCase(Locale.ROOT)).executes(ctx -> {
            var p=ctx.getSource().getPlayerOrException(); var set=disabled.computeIfAbsent(p,k->new HashSet<>());
            boolean off=set.add(c); if (!off) set.remove(c); jobs.remove(p);
            ctx.getSource().sendSuccess(()->Component.literal(c+": "+(off?"disabled":"enabled")),false); return 1;
        }));
        root.then(toggle);
        root.then(Commands.literal("reset").executes(ctx -> {
            var p=ctx.getSource().getPlayerOrException(); modes.remove(p); disabled.remove(p); jobs.remove(p);
            ctx.getSource().sendSuccess(()->Component.literal("VeinMiner: restored configured activation and category defaults"),false); return 1;
        }));
        root.then(listCommand("blocklist",BLOCKS)); root.then(listCommand("toollist",TOOLS));
        event.getDispatcher().register(root);
    }
    private LiteralArgumentBuilder<CommandSourceStack> listCommand(String name,Map<Category,ModConfigSpec.ConfigValue<String>> map) {
        var root=Commands.literal(name).requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS));
        for (Category c:Category.values()) {
            var value=map.get(c); var category=Commands.literal(c.name().toLowerCase(Locale.ROOT));
            category.then(Commands.literal("list").executes(ctx->{ctx.getSource().sendSuccess(()->Component.literal(value.get()),false);return 1;}));
            for (String op:List.of("add","remove")) category.then(Commands.literal(op).then(Commands.argument("ids",StringArgumentType.greedyString()).executes(ctx->{
                var ids=new java.util.LinkedHashSet<String>();
                for (String v:value.get().split(",")) if (!v.isBlank()) ids.add(normalize(v));
                for (String v:StringArgumentType.getString(ctx,"ids").split("[\\s,]+")) {
                    if (v.isBlank()) continue; String id=normalize(v);
                    if (Identifier.tryParse(id.startsWith("#")?id.substring(1):id)==null) continue;
                    if (op.equals("add")) ids.add(id); else ids.remove(id);
                }
                value.set(String.join(",",ids)); value.save();
                ctx.getSource().sendSuccess(()->Component.literal(name+" "+c+": "+value.get()),true);return 1;
            })));
            root.then(category);
        }
        return root;
    }
    private boolean validPosition(ServerLevel level, BlockPos pos) {
        return level.isLoaded(pos) && level.isInWorldBounds(pos) && level.getWorldBorder().isWithinBounds(pos);
    }
    private static long distanceSquared(BlockPos a, BlockPos b) {
        long x = (long)a.getX()-b.getX(), y = (long)a.getY()-b.getY(), z = (long)a.getZ()-b.getZ();
        return x*x+y*y+z*z;
    }
    private static Iterable<BlockPos> neighbors(BlockPos p, boolean diagonal) {
        List<BlockPos> result = new ArrayList<>(diagonal ? 26 : 6);
        for (int x=-1;x<=1;x++) for (int y=-1;y<=1;y++) for (int z=-1;z<=1;z++) {
            int d=Math.abs(x)+Math.abs(y)+Math.abs(z);
            if (d==0 || (!diagonal && d!=1)) continue;
            result.add(p.offset(x,y,z));
        }
        return result;
    }
    private void onBreak(BreakBlockEvent e) {
        if (e.isCanceled() || mining.get() || !(e.getPlayer() instanceof ServerPlayer p)
                || !(e.getLevel() instanceof ServerLevel level) || p.isCreative() || p.isSpectator()
                || !active(p) || LIMIT.get() <= 1 || p.getFoodData().getFoodLevel()<MIN_FOOD.get()) return;
        var state=e.getState();
        var pos=e.getPos().immutable();
        Category category=category(p,state);
        if (category==null || !usable(p,state,category) || !validPosition(level,pos)
                || state.getDestroySpeed(level,pos)<0
                || (REQUIRE_CORRECT_TOOL.get() && !p.hasCorrectToolForDrops(state))) return;
        int radius=RADIUS.get();
        boolean diagonals=DIAGONAL.get();
        var search=new Frontier<>(pos,LIMIT.get(),n->neighbors(n,diagonals),n->distanceSquared(pos,n)<=(long)radius*radius);
        jobs.put(p,new Job(level,pos,state.getBlock(),p.getMainHandItem(),radius,category,search));
    }
    private void onLogout(PlayerEvent.PlayerLoggedOutEvent e) {
        if (e.getEntity() instanceof ServerPlayer p) { jobs.remove(p); modes.remove(p); keys.remove(p); disabled.remove(p); }
    }
    private void onTick(PlayerTickEvent.Post e) {
        if (!(e.getEntity() instanceof ServerPlayer p)) return;
        Job j=jobs.get(p);
        if (j==null) return;
        if (!ENABLED.get() || !CATEGORY_ENABLED.get(j.category).get()
                || (STOP_WHEN_INACTIVE.get() && !active(p))
                || p.level()!=j.level || !p.isAlive() || p.isCreative() || p.isSpectator()
                || p.getMainHandItem()!=j.tool
                || distanceSquared(p.blockPosition(),j.origin)>(long)(j.radius+6)*(j.radius+6)
                || !validPosition(j.level,j.origin) || j.level.getBlockState(j.origin).is(j.block)) {
            jobs.remove(p); return;
        }
        // The original event was pre-break. Only continue once the original block really disappeared.
        int broken=0, scanned=0, budget=PER_TICK.get();
        mining.set(true);
        try {
            while (broken<budget && scanned++<256 && !j.search.done()) {
                ItemStack tool=p.getMainHandItem();
                if (p.getFoodData().getFoodLevel()<MIN_FOOD.get() || tool!=j.tool || (!ALL_TOOLS.get() && tool.isEmpty() && j.category!=Category.HAND)
                        || (KEEP_TOOL.get() && tool.isDamageableItem() && tool.getMaxDamage()-tool.getDamageValue()<=1)) {
                    jobs.remove(p); return;
                }
                BlockPos pos=j.search.next();
                if (pos==null) break;
                if (!validPosition(j.level,pos)) continue;
                BlockState state=j.level.getBlockState(pos);
                if (!equivalent(j.block,state) || !allowed(state,j.category) || !usable(p,state,j.category) || state.getDestroySpeed(j.level,pos)<0
                        || (REQUIRE_CORRECT_TOOL.get() && !p.hasCorrectToolForDrops(state))) continue;
                // Normal game-mode mining invokes protection events, harvesting, enchantments and durability.
                if (p.gameMode.destroyBlock(pos) && !j.level.getBlockState(pos).is(state.getBlock())) {
                    j.search.success(pos);
                    if (HUNGER_MODIFIER.get()>0) p.causeFoodExhaustion(HUNGER_MODIFIER.get()*0.025f);
                    broken++;
                }
            }
        } finally { mining.remove(); }
        if (j.search.done()) jobs.remove(p);
    }
    private record Job(ServerLevel level, BlockPos origin, Block block, ItemStack tool, int radius, Category category, Frontier<BlockPos> search) {}
}
