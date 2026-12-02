package dev.tiertagger.core;

import com.google.gson.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Function;

/** PrimeTiers uses premium usernames; its ranks do not retain account UUIDs. */
public final class PrimeClient extends BatchedRankingProvider {
 private final Function<String,CompletableFuture<MinecraftIdentityResolver.Identity>> resolve;
 private final Map<UUID,String> names=new LinkedHashMap<>();
 private Map<UUID,String> batchNames=Map.of();
 private final Map<UUID,UUID> offlineKeys=new HashMap<>();
 private long session;
 public static UUID offlineId(String name){return UUID.nameUUIDFromBytes(("OfflinePlayer:"+name).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
 @Override public boolean accepts(UUID id){return PlayerLookup.supported(id)||(id!=null&&id.version()==3&&id.variant()==2);}
 @Override public synchronized boolean usernameOnly(UUID id){return offlineKeys.containsKey(id);}
 @Override protected synchronized UUID cacheKey(UUID id){return offlineKeys.getOrDefault(id,id);}
 private synchronized void markOffline(UUID id,String name){if(offlineKeys.size()>=4096&&!offlineKeys.containsKey(id)){UUID oldest=offlineKeys.keySet().iterator().next();invalidateCached(oldest);offlineKeys.remove(oldest);}offlineKeys.put(id,UUID.nameUUIDFromBytes(("PrimeTiers/"+session+"/"+name.toLowerCase(Locale.ROOT)).getBytes(java.nio.charset.StandardCharsets.UTF_8)));}
 @Override public synchronized void disconnect(){suspend();for(UUID id:new ArrayList<>(offlineKeys.keySet()))invalidateCached(id);offlineKeys.clear();session++;}


 public PrimeClient(MinecraftIdentityResolver identities){this(URI.create("https://primetiers.net/api/players"),identities::resolve);}
 PrimeClient(URI endpoint,Function<String,CompletableFuture<MinecraftIdentityResolver.Identity>> resolve){super("prime",endpoint);this.resolve=resolve;}
 @Override protected int batchSize(){return 50;}
 @Override public synchronized void identify(UUID id,String name){
  if(!accepts(id)||name==null||!name.matches("[A-Za-z0-9_]{3,16}"))return;
  if(id.version()==3){if(!id.equals(offlineId(name)))return;markOffline(id,name);}
  if(names.size()>=4096&&!names.containsKey(id))names.remove(names.keySet().iterator().next());
  names.put(id,name);
 }
 @Override protected synchronized boolean eligible(UUID id){return names.containsKey(id);}
 @Override protected synchronized void onClear(){names.clear();offlineKeys.clear();session++;}
 @Override protected HttpRequest buildRequest(List<UUID> batch){
  Map<UUID,String> requested=new LinkedHashMap<>();
  synchronized(this){for(UUID id:batch){String name=names.get(id);if(name==null)throw new IllegalStateException("Player name unavailable");requested.put(id,name);}}
  batchNames=Map.copyOf(requested);
  String query=URLEncoder.encode(String.join(",",requested.values()),java.nio.charset.StandardCharsets.UTF_8);
  return HttpRequest.newBuilder(URI.create(endpoint+"?names="+query)).timeout(Duration.ofSeconds(10)).header("Accept","application/json").header("User-Agent","GlobalTierTagger/1.0.4").GET().build();
 }
 @Override protected BatchResult parseBatch(String json,List<UUID> batch)throws Exception {
  Map<UUID,String> requested=batchNames;
  JsonObject root=JsonParser.parseString(json).getAsJsonObject();
  JsonArray items=root.getAsJsonArray("items"),missing=root.getAsJsonArray("missing");
  if(items==null||missing==null||!root.has("count")||root.get("count").getAsInt()!=items.size())throw new IllegalArgumentException("Invalid PrimeTiers response");
  Set<String> expected=new HashSet<>();requested.values().forEach(n->expected.add(n.toLowerCase(Locale.ROOT)));
  Map<String,JsonObject> players=new HashMap<>();Set<String> absent=new HashSet<>();
  for(JsonElement item:items){JsonObject player=item.getAsJsonObject();String name=player.get("username").getAsString().toLowerCase(Locale.ROOT);if(!expected.contains(name)||players.putIfAbsent(name,player)!=null)throw new IllegalArgumentException("Unexpected or duplicate player");}
  for(JsonElement item:missing){String name=item.getAsString().toLowerCase(Locale.ROOT);if(!expected.contains(name)||players.containsKey(name)||!absent.add(name))throw new IllegalArgumentException("Invalid missing player");}
  Map<UUID,Map<String,String>> values=new HashMap<>();Map<UUID,PlayerLookup> errors=new HashMap<>();
  int epoch=epoch();Set<UUID> deferred=new HashSet<>();
  for(UUID id:batch){checkActive();String name=requested.get(id);String key=name.toLowerCase(Locale.ROOT);
   JsonObject player=players.get(key);
   if(player==null){if(absent.contains(key))values.put(id,Map.of());else errors.put(id,new PlayerLookup(PlayerLookup.Phase.FAILED,"Incomplete player response",System.currentTimeMillis()+60_000));continue;}
   String platform=player.has("platform")&&!player.get("platform").isJsonNull()?player.get("platform").getAsString().toLowerCase(Locale.ROOT):"";
   if(!Set.of("premium","cracked").contains(platform)){values.put(id,Map.of());continue;}
   if(id.version()==3){if(!id.equals(offlineId(name))){errors.put(id,new PlayerLookup(PlayerLookup.Phase.FAILED,"Offline player identity mismatch",System.currentTimeMillis()+60_000));continue;}try{markOffline(id,name);values.put(id,ProviderParsers.prime(player.toString(),name,true));}catch(RuntimeException error){errors.put(id,new PlayerLookup(PlayerLookup.Phase.FAILED,"Invalid PrimeTiers player response",System.currentTimeMillis()+60_000));}continue;}
   deferred.add(id);
   CompletableFuture<MinecraftIdentityResolver.Identity> identity;
   try{identity=resolve.apply(name);}catch(Exception e){identity=CompletableFuture.failedFuture(e);}
   identity.copy().orTimeout(120,TimeUnit.SECONDS).whenComplete((resolved,error)->{
    synchronized(this){if(!publishAllowed(id,epoch)){discardDeferred(id,epoch);return;}
     try{
      Throwable cause=error==null?null:MinecraftIdentityResolver.cause(error);
      if(cause instanceof MinecraftIdentityResolver.AccountNotFound){markOffline(id,name);publish(id,ProviderParsers.prime(player.toString(),name,true),null,300_000,epoch);}
      else if(cause!=null)publish(id,Map.of(),new PlayerLookup(PlayerLookup.Phase.FAILED,ProviderStatus.failure(cause).reason(),System.currentTimeMillis()+60_000),300_000,epoch);
      else if(!id.equals(resolved.uuid())||!name.equalsIgnoreCase(resolved.username()))publish(id,Map.of(),new PlayerLookup(PlayerLookup.Phase.FAILED,"Premium player UUID mismatch",System.currentTimeMillis()+60_000),300_000,epoch);
      else {if(offlineKeys.containsKey(id)){invalidateCached(id);offlineKeys.remove(id);}publish(id,platform.equals("premium")?ProviderParsers.prime(player.toString(),name):Map.of(),null,300_000,epoch);}
     }catch(RuntimeException failure){publish(id,Map.of(),new PlayerLookup(PlayerLookup.Phase.FAILED,"Invalid PrimeTiers player response",System.currentTimeMillis()+60_000),300_000,epoch);}
    }
   });
  }
  return new BatchResult(Map.copyOf(values),Map.copyOf(errors),300_000,Set.copyOf(deferred));
 }
}
