package dev.tiertagger.core;
import java.util.*;
import java.util.function.LongSupplier;
/** Reconcile tab membership once; dispatch providers only when a deadline is due. */
public final class RefreshScheduler {
 public record Player(UUID uuid,String name,boolean nearby){}
 private record Key(String provider,UUID player){}
 private static final class Work {final Key key;Player player;long due;Work(Key key,Player p,long due){this.key=key;player=p;this.due=due;}}
 private final Map<Key,Work> work=new HashMap<>();
 private final PriorityQueue<Work> due=new PriorityQueue<>(Comparator.comparingLong((Work w)->w.due).thenComparing(w->w.key.provider).thenComparing(w->w.key.player));
 private final LongSupplier now;private final long seed;
 public RefreshScheduler(){this(System::currentTimeMillis,new Random().nextLong());}
 public RefreshScheduler(LongSupplier clock,long seed){now=clock;this.seed=seed;}
 public void clear(){work.clear();due.clear();}
 private long spread(Key k){return Math.floorMod(k.hashCode()^seed,10_001);}
 public void reconcile(Set<String> selected,Collection<Player> players,ProviderRegistry registry){
  long time=now.getAsLong();Map<UUID,Player> current=new HashMap<>();for(Player p:players)current.put(p.uuid,p);
  registry.retainPlayers(current.keySet());
  var iterator=work.values().iterator();while(iterator.hasNext()){Work w=iterator.next();Player p=current.get(w.key.player);if(!selected.contains(w.key.provider)||p==null){due.remove(w);iterator.remove();}else if(p.nearby!=w.player.nearby||!p.name.equals(w.player.name)){due.remove(w);w.player=p;w.due=time;due.add(w);}}
  for(String provider:selected)for(Player p:players){Key key=new Key(provider,p.uuid);if(!work.containsKey(key)&&registry.accepts(provider,p.uuid)){registry.identify(provider,p.uuid,p.name);Work w=new Work(key,p,time);work.put(key,w);due.add(w);}}
  int dispatched=0;while(!due.isEmpty()&&due.peek().due<=time&&dispatched++<512){Work w=due.poll();registry.requestBackground(w.key.provider,w.player.uuid,w.player.name,w.player.nearby);long next=registry.nextBackgroundAt(w.key.provider,w.player.uuid,w.player.nearby,time);w.due=Math.max(time+1000,next)+(next>time+10_000?spread(w.key):0);due.add(w);}
 }
 public int size(){return work.size();}
}
