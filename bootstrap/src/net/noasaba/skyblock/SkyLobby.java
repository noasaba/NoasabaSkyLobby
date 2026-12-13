package net.noasaba.skyblock;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Sign;
import org.bukkit.block.data.Rotatable;
import org.bukkit.block.sign.Side;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.event.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.inventory.ItemStack;
import world.bentobox.bentobox.BentoBox;
import world.bentobox.bentobox.database.objects.Island;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.UUID;

public final class SkyLobby extends JavaPlugin implements Listener {
    private static final String WORLD = "skyblock_lobby";
    private static final int HEIGHT = 80;
    private static final String ISLAND_WORLD = "bskyblock_world";
    private static final long RESCUE_INTERVAL = Duration.ofMinutes(10).toMillis();
    private final Properties rescueClaims = new Properties();
    private Path rescueFile;
    private boolean rescueAvailable = true;
    private World lobby;
    private Location spawn;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!getConfig().getBoolean("enabled",false)) {
            getLogger().warning("設定ファイルを確認してから enabled を true にしてください。");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        sharedId=getConfig().getString("shared-island-id","").strip();
        try {
            if (!sharedId.startsWith("BSkyBlock")) throw new IllegalArgumentException();
            UUID.fromString(sharedId.substring("BSkyBlock".length()));
            sharedOwner=UUID.fromString(getConfig().getString("shared-owner-uuid","").strip());
        } catch(IllegalArgumentException invalid) {
            getLogger().severe("共有島のIDと所有者のUUIDを確認してください。");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        toolKey = new NamespacedKey(this, "sky_menu");
        lobby = Bukkit.getWorld(WORLD);
        if (lobby == null) throw new IllegalStateException("Lobby world is missing: " + WORLD);
        spawn = new Location(lobby, 0.5, HEIGHT + 1, 3.5, 180, 0);
        Bukkit.getScheduler().runTaskTimer(this,()->{
            if(!lobby.getPlayers().isEmpty())lobby.spawnParticle(Particle.PORTAL,0.5,83,-1.5,30,1.0,1.2,0.1,0.15);
        },20,6);
        Bukkit.getScheduler().runTaskLater(this,()->provision(1),120L);
        rescueFile = getDataFolder().toPath().resolve("rescue-claims.properties");
        if (Files.exists(rescueFile)) {
            try (var input = Files.newInputStream(rescueFile)) {
                rescueClaims.load(input);
                for (String value : rescueClaims.stringPropertyNames()) {
                    if (Long.parseLong(rescueClaims.getProperty(value)) < 0) throw new IllegalArgumentException("negative claim time");
                }
            } catch (IOException | IllegalArgumentException ex) {
                rescueAvailable = false;
                getLogger().severe("Could not read rescue claims: " + ex.getMessage());
            }
        }
        getServer().getPluginManager().registerEvents(this, this);
        translateHelp("AdvancedBan",
            "advancedban プラグイン情報を表示", "ban 参加を無期限に禁止", "tempban 参加を一定期間禁止",
            "ipban 接続元アドレスで参加を禁止", "tempipban 接続元アドレスで一時的に参加を禁止",
            "kick プレイヤーを退出させる", "warn 警告する", "note 管理用のメモを追加",
            "tempwarn 期限付きの警告を追加", "mute 発言を制限", "tempmute 一時的に発言を制限",
            "banlist 処分の一覧を表示", "history 処分履歴を表示", "warns 警告一覧を表示",
            "notes 管理用のメモを表示", "check プレイヤー情報を確認", "systemprefs システム設定を表示",
            "unwarn 警告を取り消す", "unnote メモを削除", "unpunish 処分を取り消す",
            "unban 参加禁止を解除", "unmute 発言制限を解除", "change-reason 処分理由を変更",
            "ipgroup 接続元が共通するアカウントを表示", "ipgroupban 接続元が共通するアカウントの参加を禁止");
        translateHelp("LunaChat", "lunachat チャットのチャンネルを管理", "tell 個別メッセージを送る",
            "reply 個別メッセージに返信", "japanize 日本語変換を切り替える");
        translateHelp("LuckPerms", "luckperms プレイヤーとグループの権限を管理");
        translateHelp("ViaVersion", "viaversion 接続バージョンの互換性を管理");
        getLogger().info("空島ロビーの準備ができました。skyblock_lobby (0, 81, 3)");
        Bukkit.getScheduler().runTaskLater(this, () -> {
            BentoBox box = BentoBox.getInstance();
            for (var mode : box.getAddonsManager().getGameModeAddons()) {
                box.getBlueprintsManager().getBlueprintBundles(mode).forEach((id, bundle) ->
                    getLogger().info("島の選択肢 " + id + " " + bundle.getDisplayName()
                        + " " + String.join(" ", bundle.getDescription())));
            }
        }, 100L);
    }

    private void translateHelp(String pluginName, String... lines) {
        for (String line : lines) {
            int space = line.indexOf(' ');
            var cmd = Bukkit.getPluginCommand(pluginName.toLowerCase(java.util.Locale.ROOT) + ":" + line.substring(0, space));
            if (cmd != null && cmd.getPlugin().getName().equalsIgnoreCase(pluginName)) {
                cmd.setDescription(line.substring(space + 1));
            }
        }
    }

    private void installLobby() {
        Path marker = getDataFolder().toPath().resolve("lobby-v1");
        if (!Files.exists(marker)) {
            buildLobby();
            lobby.save();
            try {
                Files.createDirectories(marker.getParent());
                Files.writeString(marker, "Lobby installed\n");
            } catch (IOException failure) {
                throw new IllegalStateException("Could not save lobby marker", failure);
            }
        }
        for(int x=-2;x<=2;x++)for(int y=80;y<=85;y++) {
            if(Math.abs(x)==2 || y==85 || y==80)
                lobby.getBlockAt(x,y,-2).setType((y==85||y==80)?Material.SEA_LANTERN:Material.CRYING_OBSIDIAN,false);
        }
    }

    private void buildLobby() {
        for (int x = -8; x <= 8; x++) {
            for (int z = -8; z <= 8; z++) {
                boolean rim = Math.abs(x) == 8 || Math.abs(z) == 8;
                lobby.getBlockAt(x, HEIGHT, z).setType(rim ? Material.OXIDIZED_COPPER : Material.SMOOTH_QUARTZ, false);
                if (rim) lobby.getBlockAt(x, HEIGHT + 1, z).setType(Material.LIGHT_BLUE_STAINED_GLASS, false);
            }
        }
        for (int x : new int[]{-6, 6}) {
            for (int z : new int[]{-6, 6}) {
                lobby.getBlockAt(x, HEIGHT, z).setType(Material.SEA_LANTERN, false);
            }
        }
        Block guide = lobby.getBlockAt(0, HEIGHT + 1, 0);
        guide.setType(Material.OAK_SIGN, false);
        Rotatable data = (Rotatable) guide.getBlockData();
        data.setRotation(BlockFace.SOUTH);
        guide.setBlockData(data, false);
        if (guide.getState() instanceof Sign sign) {
            for (Side face : Side.values()) {
                var side = sign.getSide(face);
                side.line(0, Component.text("NOASABA", NamedTextColor.AQUA));
                side.line(1, Component.text("空島へ", NamedTextColor.DARK_BLUE));
                side.line(2, Component.text("看板を押す", NamedTextColor.BLACK));
                side.line(3, Component.text("/menu", NamedTextColor.BLACK));
                side.setGlowingText(true);
            }
            sign.setWaxed(true);
            sign.update();
        }
        lobby.setSpawnLocation(spawn);
    }

    private NamespacedKey toolKey;


    private ItemStack icon(Material type, String name, String hint) {
        ItemStack result = new ItemStack(type);
        var meta = result.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.AQUA));
        meta.lore(List.of(Component.text(hint, NamedTextColor.YELLOW)));
        result.setItemMeta(meta);
        return result;
    }

    private ItemStack menuTool() {
        ItemStack item = icon(Material.STICK, "空島メニュー", "右クリック・タップ・しゃがむで開く");
        var meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(toolKey, PersistentDataType.BYTE, (byte)1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isTool(ItemStack item) {
        return item != null && item.getType() == Material.STICK && item.hasItemMeta()
            && item.getItemMeta().getPersistentDataContainer().has(toolKey, PersistentDataType.BYTE);
    }

    private void giveTool(Player player) {
        var bag = player.getInventory();
        for (ItemStack item : bag.getContents()) if (isTool(item)) return;
        if (isTool(player.getItemOnCursor())) return;
        int slot = bag.firstEmpty();
        if (slot < 0) {
            player.sendMessage("持ち物がいっぱいです。1枠空けて /stick で棒を受け取れます。メニューは /menu で開けます。");
            return;
        }
        bag.setItem(slot, menuTool());
        player.sendMessage("空島メニューの棒を持ち物に入れました。");
    }

    private final class Menu implements InventoryHolder {
        private final Inventory inventory = Bukkit.createInventory(this, 9, Component.text("みんなの空島 ｜ 移動と復旧"));
        Menu() {
            inventory.setItem(0, icon(Material.GRASS_BLOCK, "みんなの島へ", "仲間と同じ島のホームに移動"));
            inventory.setItem(2, icon(Material.CHEST, "復旧キットを受け取る", "苗木・土・水・溶岩 ｜ 島全体で10分に1回"));
            inventory.setItem(4, icon(Material.PLAYER_HEAD, "島の仲間", "チームを確認する"));
            inventory.setItem(6, icon(Material.COMPARATOR, "島の設定", "訪問者やブロックの保護を確認"));
            inventory.setItem(7, icon(Material.OAK_DOOR,"個人島と招待","島を選ぶ・友達を招待する"));
            inventory.setItem(8, icon(Material.COMPASS, "ロビーへ", "安全な案内所に戻る"));
        }
        @Override public Inventory getInventory() { return inventory; }
    }

    @EventHandler
    public void onLobbyHunger(FoodLevelChangeEvent event) {
        if(event.getEntity().getWorld().equals(lobby))event.setCancelled(true);
    }

    private void menu(Player player) {
        if(player.getWorld().equals(lobby))player.openInventory(new Portal(player).getInventory());
        else player.openInventory(new Menu().getInventory());
    }

    private String sharedId;
    private UUID sharedOwner;
    private static final int MEMBER = 500;
    private final Island[] rooms = new Island[1011];
    private final int[] buttons = {0,11,12,13,14,15,20,21,22,23,24};
    private NamespacedKey key(String name) { return new NamespacedKey(this, name); }
    private int active(Player p) {
        // Old player.dat files have the current island's equipment in their live inventory.
        return p.getPersistentDataContainer().getOrDefault(key("room"), PersistentDataType.INTEGER, 1);
    }
    private Island sharedIsland() { return rooms[1]; }
    private Island membership(Player p) {
        int n=active(p);
        Island island = n>0&&n<rooms.length?rooms[n]:null;
        return island != null && island.getMembers().getOrDefault(p.getUniqueId(), 0) >= MEMBER ? island : null;
    }

    private void provision(int number) {
        var box = BentoBox.getInstance();
        var manager = box.getIslands();
        var w = Bukkit.getWorld(ISLAND_WORLD);
        if (number == 1) {
            Island original = manager.getIslandById(sharedId).orElse(null);
            if (original == null || original.isDeleted() || original.isSpawn() || w == null
                    || !w.equals(original.getWorld()) || !sharedOwner.equals(original.getOwner())
                    || original.getCenter().distanceSquared(new Location(w,0,80,0))>0.01) {
                getLogger().severe("元の島を確認できないので作成を中止しました。");
                return;
            }
            installLobby();
            rooms[1]=original;
            provision(2);
            return;
        }
        if (number>10) {
            try {loadPersonal();}
            catch(Exception ex){getLogger().severe("個人島の照合に失敗 "+ex);return;}
            ready=true;
            getLogger().info("空島1〜10の準備完了");
            return;
        }
        var base = sharedIsland();
        var point = base.getCenter().clone().add((number-1)*1600,0,0);
        var record = getDataFolder().toPath().resolve("island-"+number+".id");
        try {
            if (Files.exists(record)) {
                Island island = manager.getIslandById(Files.readString(record).strip()).orElseThrow();
                if (point.distanceSquared(island.getCenter())>0.01 || island.isDeleted() || island.isSpawn()
                        || !base.getOwner().equals(island.getOwner())) throw new IOException("島の照合失敗");
                rooms[number]=island;
                provision(number+1);
                return;
            }
            if (manager.getIslandAt(point).isPresent()) throw new IOException("既存の島には上書きできません");
            var addon=box.getIWM().getAddon(w).orElseThrow();
            var templates=box.getBlueprintsManager();
            if (templates.validate(addon,"default")==null) throw new IOException("標準の設計図がありません");
            Island created=manager.createIsland(point,base.getOwner());
            if (created==null) throw new IOException("空島を登録できません");
            created.setName("空島"+number);
            created.setFlagsDefaults();
            boolean started=templates.paste(addon,created,"default",()-> Bukkit.getScheduler().runTask(this,()-> {
                var target=created.getSpawnPoint(World.Environment.NORMAL);
                if (target==null || !created.onIsland(target)) {
                    getLogger().severe("ホームが不正です。島"+number);
                    return;
                }
                manager.setHomeLocation(created,target,"");
                world.bentobox.bentobox.managers.IslandsManager.saveIsland(created).thenAccept(ok->
                    Bukkit.getScheduler().runTask(this,()->{
                        if (!ok) {getLogger().severe("保存に失敗しました。島"+number); return;}
                        try {
                            Files.writeString(record,created.getUniqueId(),java.nio.file.StandardOpenOption.CREATE_NEW);
                            rooms[number]=created;
                            Bukkit.getScheduler().runTaskLater(this,()->provision(number+1),40);
                        } catch(IOException ex) {getLogger().severe(ex.toString());}
                    }));
            }),false);
            if(!started) throw new IOException("島生成に失敗しました");
        } catch(Exception ex) {getLogger().severe("島"+number+"の準備を停止しました。"+ex);}
    }

    // Save one profile in the player's own data. The active inventory exists only once.
    private record Pack(ItemStack[] items,ItemStack[] ender,int level,float exp,int total) {
        static Pack capture(Player p) {
            return new Pack(p.getInventory().getContents(),p.getEnderChest().getContents(),
                p.getLevel(),p.getExp(),p.getTotalExperience());
        }
        byte[] encode() throws IOException {
            var buf=new java.io.ByteArrayOutputStream();
            try(var out=new java.io.DataOutputStream(buf)) {
                out.writeInt(1);
                for(var contents:new ItemStack[][]{items,ender}) {
                    byte[] payload=ItemStack.serializeItemsAsBytes(contents);
                    out.writeInt(payload.length);
                    out.write(payload);
                }
                out.writeInt(level);out.writeFloat(exp);out.writeInt(total);
            }
            return buf.toByteArray();
        }
        static Pack decode(byte[] bytes,Pack shape) throws IOException {
            if(bytes==null) return new Pack(new ItemStack[shape.items.length],new ItemStack[shape.ender.length],0,0,0);
            var in=new java.io.DataInputStream(new java.io.ByteArrayInputStream(bytes));
            if(in.readInt()!=1)throw new IOException("保存形式が違います");
            ItemStack[][] contents=new ItemStack[2][];
            for(int i=0;i<2;i++) {
                int length=in.readInt();
                if(length<=0 || length>in.available())throw new IOException("所持品データの長さが不正です");
                contents[i]=ItemStack.deserializeItemsFromBytes(in.readNBytes(length));
            }
            Pack pack=new Pack(contents[0],contents[1],in.readInt(),in.readFloat(),in.readInt());
            if(pack.items.length!=shape.items.length || pack.ender.length!=shape.ender.length || in.available()!=0
                ||pack.level<0||!Float.isFinite(pack.exp)||pack.exp<0||pack.exp>1||pack.total<0)
                throw new IOException("所持品データの照合失敗");
            return pack;
        }
        void restore(Player p) {
            p.getInventory().setContents(items);p.getEnderChest().setContents(ender);
            p.setLevel(level);p.setExp(exp);p.setTotalExperience(total);
        }
    }

    private boolean move(Player p,int next,Location destination) {
        if(!switching.add(p.getUniqueId()))return false;
        try {return transfer(p,next,destination);}
        finally {switching.remove(p.getUniqueId());}
    }

    private NamespacedKey packKey(int n){
        return key(n<=10?"pack_"+n:"pack_"+rooms[n].getUniqueId().toLowerCase(java.util.Locale.ROOT));
    }

    private boolean transfer(Player p,int next,Location destination) {
        if(p.isDead() || p.isInsideVehicle() || !p.getItemOnCursor().getType().isAir()) {
            p.sendMessage("乗り物から降り、持ち物を整理してから移動してください。");return false;
        }
        p.closeInventory();
        int before=active(p);
        if(before<0 || before>=rooms.length || (before!=0 && rooms[before]==null)){
            getLogger().severe("所属島を確認できません "+p.getUniqueId());
            return false;
        }
        if(before==next) return p.teleport(destination);
        var data=p.getPersistentDataContainer();
        var identity=key("active_island");
        String savedId=data.get(identity,PersistentDataType.STRING);
        if(before!=0 && savedId!=null && !savedId.equals(rooms[before].getUniqueId())){
            getLogger().severe("所持品と島IDが一致しません "+p.getUniqueId());
            return false;
        }
        var previous=packKey(before);
        var target=packKey(next);
        Pack carried=Pack.capture(p);
        byte[] saved=data.get(target,PersistentDataType.BYTE_ARRAY);
        Location origin=p.getLocation();
        try {
            if(data.has(previous)){
                getLogger().severe("装備の重複を検出 "+p.getUniqueId());
                p.sendMessage("保存済みの装備を保護しました。運営に連絡してください。");
                return false;
            }
            var restore=Pack.decode(next==0?null:saved,carried);
            byte[] snapshot=before==0?null:carried.encode();
            if(snapshot!=null)Pack.decode(snapshot,carried);
            if(!p.teleport(destination))return false;
            if(!p.getWorld().equals(destination.getWorld()) || p.getLocation().distanceSquared(destination)>4)
                throw new IOException("移動先が変更されました");
            if(snapshot!=null)data.set(previous,PersistentDataType.BYTE_ARRAY,snapshot);
            data.remove(target);
            data.set(key("room"),PersistentDataType.INTEGER,next);
            if(next==0)data.remove(identity);
            else data.set(identity,PersistentDataType.STRING,rooms[next].getUniqueId());
            restore.restore(p);
            giveTool(p);
            p.saveData();
            return true;
        } catch(Exception ex) {
            data.remove(previous);
            if(saved!=null)data.set(target,PersistentDataType.BYTE_ARRAY,saved);
            data.set(key("room"),PersistentDataType.INTEGER,before);
            if(savedId==null)data.remove(identity);else data.set(identity,PersistentDataType.STRING,savedId);
            carried.restore(p);
            p.teleport(origin);
            getLogger().severe("所持品切替中止 "+p.getUniqueId()+" "+ex);
            p.sendMessage("所持品の切り替えを中止しました。運営に連絡してください。");
            return false;
        }
    }

    // Search a bounded area only after checking the player's access to the island.
    // No teleport outside the target, preserve existing blocks and the saved home.
    private Location safeLanding(Island island) {
        var manager=BentoBox.getInstance().getIslands();
        Location center=island.getCenter();
        World world=center.getWorld();
        if(world==null || !ISLAND_WORLD.equals(world.getName()))return null;
        Location home=manager.getHomeLocation(island);
        if(home==null || !world.equals(home.getWorld()) || !island.onIsland(home))
            home=center.clone().add(0,5,0);
        Location start=new Location(world,home.getBlockX()+0.5,home.getBlockY(),
            home.getBlockZ()+0.5,home.getYaw(),home.getPitch());
        // Expand in shells. First try the original position and the space just above it.
        for(int r=0;r<=12;r++) {
            for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++){
                boolean edge=Math.max(Math.abs(dx),Math.abs(dz))==r;
                for(int j=edge?0:2*r-1;j<=2*r;j++){
                    int dy=(j%2==0)?-j/2:(j+1)/2;
                    Location point=start.clone().add(dx,dy,dz);
                    if(landingClear(island,point) && manager.isSafeLocation(point))return point;
                    if(r==0){
                        Location above=start.clone().add(0,1,0);
                        if(landingClear(island,above) && manager.isSafeLocation(above))return above;
                    }
                }
            }
        }
        // Last resort: an empty 3x3 platform, with two clear blocks overhead.
        // Never replace air occupied by an entity, fluid, plant or building.
        for(int dy=2;dy<=12;dy++){
            Location feet=start.clone().add(0,dy,0);
            if(feet.getBlockY()+1>=world.getMaxHeight())break;
            if(feet.getBlockY()<=world.getMinHeight())continue;
            var pad=new java.util.ArrayList<Block>(9);
            for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++){
                Location tile=feet.clone().add(x,-1,z);
                if(!island.onIsland(tile))continue;
                Block b=tile.getBlock();
                if(b.getType().isAir() && b.getRelative(BlockFace.UP).getType().isAir()
                    && b.getRelative(BlockFace.UP,2).getType().isAir())pad.add(b);
            }
            if(pad.size()!=9 || !world.getNearbyEntities(feet.clone().add(0,0.5,0),1.5,1.5,1.5).isEmpty())continue;
            for(Block b:pad)b.setType(Material.DIRT,false);
            if(landingClear(island,feet) && manager.isSafeLocation(feet)){
                getLogger().info("帰還用の土の足場を設置 "+feet);
                return feet;
            }
            for(Block b:pad)b.setType(Material.AIR,false);
        }
        return null;
    }

    private boolean landingClear(Island island,Location point){
        World world=point.getWorld();
        int y=point.getBlockY();
        if(y<=world.getMinHeight() || y+1>=world.getMaxHeight() || !island.onIsland(point))return false;
        Block feet=point.getBlock();
        if(!feet.getType().isAir() || !feet.getRelative(BlockFace.UP).getType().isAir())return false;
        Block floor=feet.getRelative(BlockFace.DOWN);
        if(!floor.getType().isSolid() || floor.isPassable())return false;
        switch(floor.getType()){
            case MAGMA_BLOCK, CACTUS, CAMPFIRE, SOUL_CAMPFIRE, POWDER_SNOW, POINTED_DRIPSTONE -> {return false;}
            default -> {}
        }
        // Require a collision surface under the center of the player's feet.
        for(var box:floor.getCollisionShape().getBoundingBoxes()){
            if(box.getMaxY()>=0.5 && box.getMaxY()<=1.0 && box.getMinX()<=0.5 &&
                box.getMaxX()>=0.5 && box.getMinZ()<=0.5 && box.getMaxZ()>=0.5)return true;
        }
        return false;
    }

    private void select(Player p,int number) {
        if(!ready || number<1 || number>=rooms.length || !p.isOnline())return;
        Island target=rooms[number];
        if(target==null){p.sendMessage("この島はまだ準備中です。");return;}
        var id=p.getUniqueId();
        var manager=BentoBox.getInstance().getIslands();
        var mark=key(number==1?"joined_shared":"joined_"+number);
        var data=p.getPersistentDataContainer();
        boolean member=target.getMembers().getOrDefault(id,0)>=MEMBER;
        if(target.isDeleted() || target.isSpawn())return;
        if(number>10 && (!member || !Integer.valueOf(number).equals(owned.get(target.getOwner())))){
            p.sendMessage("島主からの招待を承認してください。");return;
        }
        if(target.isBanned(id)||(!member && (data.has(mark)||target.getMembers().containsKey(id)))) {
            p.sendMessage("この島は島主の許可が必要です。");return;
        }
        Location dest=safeLanding(target);
        if(dest==null) {
            p.sendMessage("ホームの上に土の足場を作る空間がありません。運営に連絡してください。");return;
        }
        if(!member) {
            int count=target.getMemberSet(MEMBER).size();
            if(count>=manager.getMaxMembers(target,MEMBER))manager.setMaxMembers(target,MEMBER,count+1);
            manager.setJoinTeam(target,id);
        }
        if(target.getMembers().getOrDefault(id,0)<MEMBER)return;
        if(number<=10)data.set(mark,PersistentDataType.STRING,target.getUniqueId());
        if(move(p,number,dest)){
            manager.setPrimaryIsland(id,target);
            p.sendMessage((number<=10?"空島"+number:name(target.getOwner())+" さんの個人島")+"に合流しました。/spawn でロビーへ戻れます。");
        }
    }

    private final Invitations offers=new Invitations(java.time.Clock.systemUTC());
    private final java.util.Map<UUID,Integer> owned=new java.util.LinkedHashMap<>();
    private boolean building;
    private Path record(int slot){return getDataFolder().toPath().resolve("private-"+slot+".id");}
    private Location site(int slot){
        return rooms[1].getCenter().clone().add(Invitations.x(slot),0,Invitations.z(slot));
    }
    private void loadPersonal() throws IOException {
        var manager=BentoBox.getInstance().getIslands();
        for(int n=11;n<rooms.length;n++){
            if(!Files.exists(record(n)))continue;
            String ref=Files.readString(record(n)).strip();
            if(ref.startsWith("PENDING ")){
                building=true;
                getLogger().severe("未完了の個人島 "+n+" があるので追加作成を停止しました");
                continue;
            }
            var island=manager.getIslandById(ref).orElseThrow();
            if(island.getOwner()==null || island.isDeleted() || island.isSpawn()
                  || site(n).distanceSquared(island.getCenter())>0.01
                  || owned.putIfAbsent(island.getOwner(),n)!=null)
                throw new IOException("個人島の登録が一致しません "+n);
            rooms[n]=island;
        }
        var registered=new java.util.HashSet<String>();
        for(Island island:rooms)if(island!=null)registered.add(island.getUniqueId());
        for(Island island:manager.getIslands(rooms[1].getWorld())){
            if(!island.isDeleted() && !island.isSpawn() && !registered.contains(island.getUniqueId())){
                building=true;
                getLogger().severe("未照合の島があるため個人島の新規作成を停止 "+island.getUniqueId());
            }
        }
    }
    private void createPersonal(Player p) {
        UUID uid=p.getUniqueId();
        if(!ready || building){p.sendMessage("島を準備しています。少し待ってください。");return;}
        if(owned.containsKey(uid)){p.sendMessage("個人島は1人1つです。/my home で移動できます。");return;}
        var box=BentoBox.getInstance();
        var manager=box.getIslands();
        int found=11;
        while(found<rooms.length && (rooms[found]!=null || Files.exists(record(found))
                || manager.getIslandAt(site(found)).isPresent()))found++;
        if(found==rooms.length){p.sendMessage("個人島の空き枠がありません。");return;}
        final int slot=found;
        Location point=site(slot);
        building=true;
        try {
            var addon=box.getIWM().getAddon(point.getWorld()).orElseThrow();
            var templates=box.getBlueprintsManager();
            if(templates.validate(addon,"default")==null)throw new IOException("設計図がありません");
            Files.writeString(record(slot),"PENDING "+uid,java.nio.file.StandardOpenOption.CREATE_NEW);
            Island island=manager.createIsland(point,uid);
            if(island==null || !uid.equals(island.getOwner()))throw new IOException("登録失敗");
            island.setFlagsDefaults();
            island.setName(p.getName()+" の空島");
            p.sendMessage("個人島を作っています。完成したらお知らせします。");
            if(active(p)>0 && membership(p)!=null)manager.setPrimaryIsland(uid,membership(p));
            if(!templates.paste(addon,island,"default",()->Bukkit.getScheduler().runTask(this,()->{
                var loc=island.getSpawnPoint(World.Environment.NORMAL);
                if(loc==null || !island.onIsland(loc)){failedBuild(uid,"着地点不明");return;}
                manager.setHomeLocation(island,loc,"");
                world.bentobox.bentobox.managers.IslandsManager.saveIsland(island).whenComplete((ok,err)->
                  Bukkit.getScheduler().runTask(this,()->{
                    try {
                        if(err!=null||!Boolean.TRUE.equals(ok))throw new IOException("保存失敗",err);
                        Path tmp=Files.createTempFile(getDataFolder().toPath(),"personal-",".tmp");
                        Files.writeString(tmp,island.getUniqueId());
                        Files.move(tmp,record(slot),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
                        rooms[slot]=island;
                        owned.put(uid,slot);
                        building=false;
                        Player owner=Bukkit.getPlayer(uid);
                        if(owner!=null)owner.sendMessage("個人島が完成しました！ /my home または棒の「自分の島」で移動できます。");
                    } catch(Exception ex){failedBuild(uid,ex.toString());}
                  }));
            }),false))throw new IOException("生成失敗");
        } catch(Exception ex){failedBuild(uid,ex.toString());}
    }
    private void failedBuild(UUID uid,String reason){
        getLogger().severe("個人島の追加を停止 "+uid+" "+reason);
        Player owner=Bukkit.getPlayer(uid);
        if(owner!=null)owner.sendMessage("島の作成を中断しました。運営に連絡してください。");
    }
    private String name(UUID uid){
        String n=Bukkit.getOfflinePlayer(uid).getName();
        return n==null?uid.toString():n;
    }
    private void invite(Player owner,Player guest){
        UUID id=owner.getUniqueId();
        Integer slot=owned.get(id);
        if(slot==null){owner.sendMessage("先に /my create で個人島を作ってください。");return;}
        if(guest==null || !guest.isOnline() || !owner.canSee(guest)){owner.sendMessage("オンラインの相手を指定してください。");return;}
        UUID who=guest.getUniqueId();
        Island island=rooms[slot];
        if(!id.equals(island.getOwner()) || island.isBanned(who) || island.getMembers().getOrDefault(who,0)>=MEMBER
            || !offers.offer(id,who)){owner.sendMessage("招待済み、または招待できない相手です。");return;}
        guest.sendMessage(owner.getName()+" さんの個人島に招待されました。10分以内に /my accept "+owner.getName()+" または棒の「届いた招待」で承認できます。");
        owner.sendMessage(guest.getName()+" さんを招待しました。");
    }
    private void accept(Player guest,UUID owner){
        UUID id=guest.getUniqueId();
        Integer slot=owned.get(owner);
        if(slot==null || !offers.pending(owner,id)){guest.sendMessage("有効な招待がありません。");return;}
        Island island=rooms[slot];
        var manager=BentoBox.getInstance().getIslands();
        if(!owner.equals(island.getOwner()) || island.isBanned(id) || island.isDeleted()
            || island.getMemberSet(MEMBER).size()>=manager.getMaxMembers(island,MEMBER)){
            guest.sendMessage("この島には現在参加できません。");return;
        }
        if(island.getMembers().getOrDefault(id,0)<MEMBER)manager.setJoinTeam(island,id);
        if(island.getMembers().getOrDefault(id,0)<MEMBER){guest.sendMessage("参加に失敗しました。");return;}
        offers.consume(owner,id);
        guest.sendMessage("招待を承認しました。棒の「参加中の個人島」からも移動できます。");
        Player host=Bukkit.getPlayer(owner);
        if(host!=null)host.sendMessage(guest.getName()+" さんが招待を承認しました。");
        select(guest,slot);
    }
    private void removeGuest(Player actor,int slot,UUID guest){
        Island island=rooms[slot];
        UUID owner=island.getOwner(),id=actor.getUniqueId();
        if(slot<=10 || guest.equals(owner) || !(id.equals(owner)||id.equals(guest)))return;
        if(offers.consume(owner,guest))actor.sendMessage("招待を取り消しました。");
        if(island.getMembers().getOrDefault(guest,0)<MEMBER)return;
        Player target=Bukkit.getPlayer(guest);
        if(target!=null && active(target)==slot && !move(target,0,spawn)){
            actor.sendMessage("所持品の保護のため移動できません。後でお試しください。");return;
        }
        var manager=BentoBox.getInstance().getIslands();
        manager.removePlayer(island,guest);
        world.bentobox.bentobox.managers.IslandsManager.saveIsland(island).whenComplete((ok,err)->{
            if(!Boolean.TRUE.equals(ok))getLogger().severe("脱退の保存に失敗 "+island.getUniqueId());
        });
        actor.sendMessage(name(guest)+" さんが個人島から退出しました。");
        if(target!=null && target!=actor)target.sendMessage("個人島のメンバーから外れました。");
    }
    private void personal(Player p,String[] args){
        UUID id=p.getUniqueId();
        Integer mine=owned.get(id);
        String who=args.length>1?args[1]:"";
        switch(args.length==0?"":args[0].toLowerCase(java.util.Locale.ROOT)){
            case "create" -> createPersonal(p);
            case "home" -> {
                if(mine==null)p.sendMessage("先に /my create で個人島を作ってください。");
                else select(p,mine);
            }
            case "invite" -> {if(who.isEmpty())listPanel(p,2,0);else invite(p,Bukkit.getPlayerExact(who));}
            case "accept","visit" -> {
                if(who.isEmpty()){listPanel(p,args[0].equalsIgnoreCase("accept")?1:0,0);return;}
                for(var e:owned.entrySet())if(name(e.getKey()).equalsIgnoreCase(who)){
                    if(args[0].equalsIgnoreCase("accept"))accept(p,e.getKey());else select(p,e.getValue());
                    return;
                }
                p.sendMessage("島主の名前を確認してください。");
            }
            case "members","kick" -> {
                if(mine==null){p.sendMessage("自分の個人島がありません。");return;}
                if(args[0].equalsIgnoreCase("members")){
                    p.sendMessage("個人島の仲間："+String.join("、",rooms[mine].getMemberSet(MEMBER).stream().map(this::name).toList()));return;
                }
                for(UUID guest:List.copyOf(rooms[mine].getMembers().keySet()))
                    if(!id.equals(guest)&&name(guest).equalsIgnoreCase(who)){removeGuest(p,mine,guest);return;}
                Player guest=Bukkit.getPlayerExact(who);
                if(guest!=null&&offers.pending(id,guest.getUniqueId()))removeGuest(p,mine,guest.getUniqueId());
                else p.sendMessage("対象のメンバーが見つかりません。");
            }
            case "leave" -> {
                int n=active(p);
                if(n<=10 || rooms[n].getOwner().equals(id)){p.sendMessage("参加先の個人島で実行してください。島主は脱退できません。");return;}
                removeGuest(p,n,id);
            }
            default -> p.openInventory(new Portal(p).getInventory());
        }
    }
    private class Panel implements InventoryHolder {
        final Inventory inv;
        final java.util.Map<Integer,Runnable> actions=new java.util.HashMap<>();
        Panel(String title){inv=Bukkit.createInventory(this,54,Component.text(title));}
        void button(int at,Material item,String title,String hint,Runnable action){
            inv.setItem(at,icon(item,title,hint));actions.put(at,action);
        }
        public Inventory getInventory(){return inv;}
    }
    private void listPanel(Player p,int mode,int page){
        UUID id=p.getUniqueId();
        Panel pane=new Panel(List.of("参加中の個人島","届いた招待","友達を招待").get(mode));
        var choices=new java.util.ArrayList<UUID>();
        if(mode==2){
            if(!owned.containsKey(id)){p.sendMessage("先に自分の個人島を作ってください。");return;}
            for(Player other:Bukkit.getOnlinePlayers())if(other!=p && p.canSee(other))choices.add(other.getUniqueId());
        } else for(var e:owned.entrySet()){
            if(mode==1?offers.pending(e.getKey(),id):!e.getKey().equals(id)
                    && rooms[e.getValue()].getMembers().getOrDefault(id,0)>=MEMBER)choices.add(e.getKey());
        }
        for(int i=page*45;i<choices.size() && i<(page+1)*45;i++){
            UUID who=choices.get(i);
            pane.button(i%45,Material.PLAYER_HEAD,name(who),List.of("移動する","承認して参加する","10分間有効の招待を送る").get(mode),()->{
                if(mode==2)invite(p,Bukkit.getPlayer(who));
                else if(mode==1)accept(p,who);
                else select(p,owned.get(who));
            });
        }
        if(choices.isEmpty())pane.inv.setItem(22,icon(Material.PAPER,"該当する人がいません","下の矢印で戻れます"));
        pane.button(49,Material.ARROW,"戻る","空島を選ぶ",()->personal(p,new String[0]));
        if(page>0)pane.button(45,Material.ARROW,"前へ","",()->listPanel(p,mode,page-1));
        if(choices.size()>(page+1)*45)pane.button(53,Material.ARROW,"次へ","",()->listPanel(p,mode,page+1));
        p.openInventory(pane.inv);
    }

    private final class Portal extends Panel {
        Portal(Player p){
            super("空島を選ぶ ｜ 同じ番号で合流");
            if(p!=null){
                boolean exists=owned.containsKey(p.getUniqueId());
                button(37,Material.OAK_DOOR,exists?"自分の島":"個人島を作る",exists?"自分の島に移動":"1人1島 ｜ 無料",()->personal(p,new String[]{exists?"home":"create"}));
                button(39,Material.MAP,"参加中の個人島","友達の島へ移動",()->listPanel(p,0,0));
                button(41,Material.WRITABLE_BOOK,"届いた招待","承認して参加",()->listPanel(p,1,0));
                button(43,Material.PLAYER_HEAD,"友達を招待","オンラインの人を選ぶ",()->listPanel(p,2,0));
            }
            for(int i=1;i<=10;i++){
                final int n=i;
                long online=Bukkit.getOnlinePlayers().stream().filter(other->active(other)==n && !other.getWorld().equals(lobby)).count();
                ItemStack item=icon(rooms[i]==null?Material.GRAY_DYE:(i==1?Material.GRASS_BLOCK:Material.OAK_SAPLING),
                    "空島 "+i+(i==1?" ｜ いつもの島":""),rooms[i]==null?"準備中":online+"人がプレイ中 ｜ クリックで参加");
                item.setAmount(i);inv.setItem(buttons[i],item);
                if(p!=null)actions.put(buttons[i],()->select(p,n));
            }
        }
    }
    private void home(Player player) {
        if(player.getWorld().equals(lobby)){menu(player);return;}
        if (membership(player) == null) {
            player.sendMessage("参加している島が見つかりません。島主にチームへの招待をお願いしてください。");
            return;
        }
        select(player,active(player));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIslandSpawn(PlayerCommandPreprocessEvent event) {
        String command = event.getMessage().strip().toLowerCase(java.util.Locale.ROOT);
        if(command.matches("/(?:[a-z0-9_-]+:)?(?:island|is|skyblock|sb)(?:\\s+.*)?")) {
            if(event.getPlayer().getWorld().equals(lobby)) {
                event.setCancelled(true);menu(event.getPlayer());return;
            }
            if(!command.matches("/(?:island|is|skyblock|sb)(?:\\s+(?:spawn|go|home|team|settings|help))?")){
                event.setCancelled(true);event.getPlayer().sendMessage("島の移動は /spawn から行ってください。");return;
            }
        }
        if (command.matches("/(?:island|is|skyblock|sb)\\s+(?:spawn|home|go)")) {
            event.setCancelled(true);
            home(event.getPlayer());
        }
    }

    private volatile boolean ready;
    @EventHandler
    public void beforeLogin(org.bukkit.event.player.AsyncPlayerPreLoginEvent event) {
        if (!ready || Files.exists(getDataFolder().toPath().resolve("maintenance.lock")))
            event.disallow(org.bukkit.event.player.AsyncPlayerPreLoginEvent.Result.KICK_OTHER,
                Component.text("空島と荷物を確認中です。少し待ってから入り直してください。"));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // A mounted player may rejoin with the vehicle restored by Paper.
        if(player.isInsideVehicle())player.leaveVehicle();
        if(!move(player,0,spawn)){
            player.kick(Component.text("島の荷物を保護するためログインを中止しました。運営に連絡してください。"));
            return;
        }
        giveTool(player);
        player.sendMessage(Component.text("光の門に入るか棒を使ってください。友達と同じ番号を選ぶと合流できます。",NamedTextColor.AQUA));
    }

    @EventHandler(ignoreCancelled=true, priority=EventPriority.HIGHEST)
    public void boundary(PlayerTeleportEvent event) {
        Player p=event.getPlayer();
        if(switching.contains(p.getUniqueId()))return;
        Location to=event.getTo();
        if(to==null)return;
        if(active(p)==0) {
            if(!lobby.equals(to.getWorld())) event.setCancelled(true);
        } else {
            Island island=membership(p);
            if(island==null || !island.inIslandSpace(to)
                    || !to.getWorld().getName().startsWith(ISLAND_WORLD))event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled=true)
    public void onPickup(EntityPickupItemEvent e) {
        if(e.getEntity() instanceof Player p && p.getWorld().equals(lobby))e.setCancelled(true);
    }

    private final java.util.Set<java.util.UUID> switching=new java.util.HashSet<>();

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        Bukkit.getScheduler().runTaskLater(this, () -> {
            Player p=event.getPlayer();
            if(!p.isOnline())return;
            var island=membership(p);
            if(island==null || !island.inIslandSpace(p.getLocation()))move(p,0,spawn);
            giveTool(p);
        }, 10L);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getAction() == Action.PHYSICAL) return;
        if (isTool(event.getItem())) {
            event.setCancelled(true);
            if (event.getAction() != Action.LEFT_CLICK_AIR) menu(event.getPlayer());
            return;
        }
        Block block = event.getClickedBlock();
        if (block == null || !block.getWorld().equals(lobby) || event.getHand() == EquipmentSlot.OFF_HAND) return;
        event.setCancelled(true);
        if (block.getX() == 0 && block.getY() == HEIGHT + 1 && block.getZ() == 0 && block.getState() instanceof Sign)
            menu(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onSneak(PlayerToggleSneakEvent event) {
        Player player = event.getPlayer();
        if (event.isSneaking() && isTool(player.getInventory().getItemInMainHand())) menu(player);
    }

    @EventHandler
    public void onEntity(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (isTool(player.getInventory().getItem(event.getHand()))) {
            event.setCancelled(true);
            menu(player);
        }
    }

    @EventHandler
    public void onToolDrop(PlayerDropItemEvent event) {
        if (event.getPlayer().getWorld().equals(lobby) || isTool(event.getItemDrop().getItemStack())) event.setCancelled(true);
    }

    @EventHandler
    public void onToolDeath(PlayerDeathEvent event) {
        event.getDrops().removeIf(this::isTool);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder() instanceof Panel || event.getView().getTopInventory().getHolder() instanceof Menu || isTool(event.getOldCursor()))
            event.setCancelled(true);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if(event.getView().getTopInventory().getHolder() instanceof Panel panel){
            event.setCancelled(true);
            Runnable action=panel.actions.get(event.getRawSlot());
            if(action!=null)Bukkit.getScheduler().runTask(this,()->{
                if(player.isOnline() && player.getOpenInventory().getTopInventory().getHolder()==panel){
                    player.closeInventory();action.run();
                }
            });
            return;
        }
        if (!(event.getView().getTopInventory().getHolder() instanceof Menu)) {
            boolean hotkey = event.getHotbarButton() >= 0 && isTool(player.getInventory().getItem(event.getHotbarButton()));
            boolean off = event.getClick() == ClickType.SWAP_OFFHAND && isTool(player.getInventory().getItemInOffHand());
            if ((isTool(event.getCursor()) || isTool(event.getCurrentItem()) || hotkey || off)
                && (event.getClickedInventory() != player.getInventory() || event.isShiftClick()
                || event.getSlot() >= 36 || event.getClick() == ClickType.DOUBLE_CLICK))
                event.setCancelled(true);
            return;
        }
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (slot < 0 || slot > 8 || (slot % 2 != 0 && slot!=7)) return;
        var top = event.getView().getTopInventory();
        Bukkit.getScheduler().runTask(this, () -> {
            if (!player.isOnline() || !player.getOpenInventory().getTopInventory().equals(top)) return;
            player.closeInventory();
            switch (slot) {
                case 0 -> home(player);
                case 2 -> rescue(player);
                case 4 -> player.performCommand("island team");
                case 6 -> player.performCommand("island settings");
                case 7 -> personal(player,new String[0]);
                case 8 -> move(player,0,spawn);
            }
        });
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (event.getBlock().getWorld().equals(lobby)) event.setCancelled(true);
    }
    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (event.getBlock().getWorld().equals(lobby)) event.setCancelled(true);
    }
    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent event) {
        if (event.getLocation().getWorld().equals(lobby)) event.setCancelled(true);
    }
    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player && event.getEntity().getWorld().equals(lobby)) event.setCancelled(true);
    }
    @EventHandler(ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Location to = event.getTo();
        if(to.getWorld().equals(lobby)){
            if(to.getY()<HEIGHT)event.setTo(spawn.clone());
            else if(to.getBlockZ()==-2 && Math.abs(to.getBlockX())<=1 && event.getFrom().getBlockZ()!=-2)
                menu(event.getPlayer());
        } else {
            Island island=membership(event.getPlayer());
            if(island==null || !island.inIslandSpace(to))
                event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onVoidDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        String world = player.getWorld().getName();
        EntityDamageEvent damage = player.getLastDamageCause();
        if (!(world.equals(ISLAND_WORLD) || world.equals(ISLAND_WORLD + "_nether") || world.equals(ISLAND_WORLD + "_the_end"))
                || damage == null || damage.getCause() != EntityDamageEvent.DamageCause.VOID) return;
        event.setKeepInventory(true);
        event.getDrops().clear();
        event.setKeepLevel(true);
        event.setDroppedExp(0);
        player.sendMessage(Component.text("奈落に落ちました。持ち物と経験値は保護されます。", NamedTextColor.AQUA));
    }

    private void rescue(Player player) {
        if (!rescueAvailable) {
            player.sendMessage("救済の記録を読み込めません。運営に連絡してください。");
            return;
        }
        if (!player.getWorld().getName().equals(ISLAND_WORLD)) {
            player.sendMessage("島を選んで地上に戻ってから /rescue を入力してください。");
            return;
        }
        Island island = membership(player);
        if (island == null || (!player.getWorld().equals(lobby) && !island.onIsland(player.getLocation()))) {
            player.sendMessage("復旧キットは参加中の島の地上で受け取れます。");
            return;
        }
        String islandKey = "island." + island.getUniqueId();
        long now = System.currentTimeMillis();
        long last = claimTime(islandKey);
        long remaining = RESCUE_INTERVAL - (now - last);
        if (remaining > 0) {
            player.sendMessage("復旧キットはあと約 " + ((remaining + 59_999) / 60_000) + " 分で受け取れます。");
            return;
        }
        List<ItemStack> kit = List.of(new ItemStack(Material.OAK_SAPLING), new ItemStack(Material.DIRT, 2),
            new ItemStack(Material.WATER_BUCKET), new ItemStack(Material.LAVA_BUCKET));
        long empty = Arrays.stream(player.getInventory().getStorageContents())
            .filter(item -> item == null || item.getType().isAir()).count();
        if (empty < kit.size()) {
            player.sendMessage("持ち物を4枠空けてから、もう一度 /rescue を入力してください。");
            return;
        }

        // Keep the cooldown even across a restart. Do not give items if it cannot be saved.
        Properties next = new Properties();
        next.putAll(rescueClaims);
        next.setProperty(islandKey, Long.toString(now));
        Path temporary = null;
        try {
            temporary = Files.createTempFile(rescueFile.getParent(), "rescue-", ".tmp");
            try (var output = Files.newOutputStream(temporary)) {
                next.store(output, "Last claim by island (milliseconds since epoch)");
            }
            Files.move(temporary, rescueFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            if (temporary != null) {
                try { Files.deleteIfExists(temporary); } catch (IOException cleanup) { failure.addSuppressed(cleanup); }
            }
            getLogger().warning("Could not save rescue claim: " + failure.getMessage());
            player.sendMessage("復旧キットの記録を保存できません。運営に連絡してください。");
            return;
        }
        rescueClaims.putAll(next);
        player.getInventory().addItem(kit.toArray(ItemStack[]::new));
        player.sendMessage(Component.text("復旧キットを受け取りました。苗木・土・水・溶岩が入っています。", NamedTextColor.GREEN));
    }

    private long claimTime(String key) {
        return Long.parseLong(rescueClaims.getProperty(key, "0"));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("skycheck")) {
            var inv = new Menu().getInventory();
            sender.sendMessage("メニュー棒の識別：" + isTool(menuTool()));
            for (ItemStack item : inv.getContents()) if (item != null) sender.sendMessage(item.getType().name());
            var portal=new Portal(null);
            for(int i=1;i<=10;i++)sender.sendMessage("空島"+i+" "+(rooms[i]==null?"準備中":rooms[i].getUniqueId())+" "+portal.getInventory().getItem(buttons[i]).getAmount());
        } else if (!(sender instanceof Player player)) {
            sender.sendMessage("プレイヤー専用コマンドです。");
        } else if (command.getName().equals("my")) {
            personal(player,args);
        } else if (command.getName().equals("rescue")) {
            rescue(player);
        } else if (command.getName().equals("skymenu")) {
            giveTool(player);
            menu(player);
        } else if (command.getName().equals("islandspawn")) {
            home(player);
        } else {
            move(player,0,spawn);
        }
        return true;
    }
}
