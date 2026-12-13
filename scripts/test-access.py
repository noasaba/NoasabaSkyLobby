"""Use the same select/invite/accept/removal methods with in-memory server doubles."""
import subprocess,tempfile
from pathlib import Path
src=Path("bootstrap/src/net/noasaba/skyblock/SkyLobby.java").read_text()
methods=src[src.index("    private void select("):src.index("    private boolean building;")]
methods+=src[src.index("    private void invite("):src.index("    private void personal(")]
methods=methods.replace('world.bentobox.bentobox.managers.IslandsManager','Manager')
test="""package net.noasaba.skyblock;
import java.util.*;
class Access {
 static final int MEMBER=500;
 boolean ready=true;
 Island[] rooms=new Island[1011];
 static class Player {
  UUID id=UUID.randomUUID();
  int slot=0;
  boolean online=true, movable=true;
  Player(){Bukkit.players.put(id,this);}
  UUID getUniqueId(){return id;}
  String getName(){return id.toString();}
  boolean isOnline(){return online;}
  boolean canSee(Player p){return p.online;}
  void sendMessage(String s){}
  Data data=new Data();
  Data getPersistentDataContainer(){return data;}
 }
 static class Bukkit {
  static Map<UUID,Player> players=new HashMap<>();
  static Player getPlayer(UUID id){Player p=players.get(id);return p.online?p:null;}
 }
 static class Data {
  Set<String> marks=new HashSet<>();
  void set(String k,Object type,String v){marks.add(k);}
  boolean has(String k){return marks.contains(k);}
 }
 static class PersistentDataType {static String STRING="";}
 String key(String k){return k;}
 String name(UUID id){return id.toString();}
 int active(Player p){return p.slot;}
 java.util.logging.Logger getLogger(){return java.util.logging.Logger.getGlobal();}
 static class Location {}
 Location spawn=new Location();
 Location safeLanding(Island i){return new Location();}
 boolean move(Player p,int n,Location d){if(!p.movable)return false;p.slot=n;return true;}
 static class Island {
  UUID owner; boolean deleted;
  Map<UUID,Integer> members=new HashMap<>();
  Set<UUID> banned=new HashSet<>();
  Island(Player p){owner=p.id;members.put(owner,1000);}
  UUID getOwner(){return owner;}
  boolean isDeleted(){return deleted;}
  boolean isSpawn(){return false;}
  boolean isBanned(UUID id){return banned.contains(id);}
  String getUniqueId(){return owner.toString();}
  Map<UUID,Integer> getMembers(){return members;}
  Set<UUID> getMemberSet(int n){return members.keySet();}
  boolean onIsland(Location l){return true;}
 }
 static class BentoBox {
  static BentoBox getInstance(){return new BentoBox();}
  Manager getIslands(){return new Manager();}
 }
 static class Manager {
  Location getHomeLocation(Island i){return new Location();}
  boolean isSafeLocation(Location l){return true;}
  int getMaxMembers(Island i,int n){return 30;}
  void setMaxMembers(Island i,int n,int count){}
  void setJoinTeam(Island i,UUID id){i.members.put(id,500);}
  void setPrimaryIsland(UUID id,Island i){}
  void removePlayer(Island i,UUID id){i.members.remove(id);}
  static java.util.concurrent.CompletableFuture<Boolean> saveIsland(Island i){
   return java.util.concurrent.CompletableFuture.completedFuture(true);
  }
 }
"""+methods+"""
 void run(){
  Player a=new Player(),b=new Player(),c=new Player();
  rooms[1]=new Island(a);rooms[11]=new Island(a);rooms[12]=new Island(c);
  owned.put(a.id,11);owned.put(c.id,12);
  select(b,1);assert b.slot==1;
  select(b,11);assert b.slot==1 && !rooms[11].members.containsKey(b.id);
  invite(b,c);assert !offers.pending(b.id,c.id);
  invite(a,b);select(b,11);assert b.slot==1;
  accept(c,a.id);assert c.slot==0;
  accept(b,c.id);assert b.slot==1;
  a.online=false;
  accept(b,a.id);assert b.slot==11 && rooms[11].members.get(b.id)==500;
  assert !offers.pending(a.id,b.id);
  select(b,12);assert b.slot==11;
  removeGuest(c,11,b.id);assert b.slot==11;
  b.movable=false;removeGuest(a,11,b.id);assert rooms[11].members.containsKey(b.id);
  b.movable=true;removeGuest(a,11,b.id);assert b.slot==0 && !rooms[11].members.containsKey(b.id);
  assert rooms[1].members.containsKey(b.id);
  accept(b,a.id);select(b,11);assert b.slot==0;
  a.online=true;invite(a,b);rooms[11].banned.add(b.id);accept(b,a.id);assert b.slot==0;
  rooms[11].banned.clear();removeGuest(a,11,b.id);assert !offers.pending(a.id,b.id);
  invite(a,b);accept(b,a.id);removeGuest(b,11,b.id);assert b.slot==0;
  removeGuest(a,11,a.id);assert rooms[11].members.get(a.id)==1000;
  select(b,1);assert b.slot==1;
  System.out.println("PASS shared join, private denial, invite/accept, offline owner, ban, kick, leave, failed move and owner protection (mock server)");
 }
 public static void main(String[] args){new Access().run();}
}
"""
with tempfile.TemporaryDirectory() as tmp:
 p=Path(tmp)/"Access.java";p.write_text(test)
 jar="build/NoasabaSkyLobby.jar"
 subprocess.run(["javac","-cp",jar,"-d",tmp,str(p)],check=True)
 subprocess.run(["java","-ea","-cp",jar+":"+tmp,"net.noasaba.skyblock.Access"],check=True)
