package dev.tiertagger.core;

import com.google.gson.*;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class SchedulingAndOfflineTest {
 @Test void invalidOfflineRecordDoesNotDiscardAnotherPlayersRank()throws Exception{
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/",e->ProviderSafetyTest.respond(e,200,"{\"count\":2,\"items\":["+player("GoodOffline","cracked")+","+player("BadOffline","cracked").replace("HT3","broken")+"],\"missing\":[]}"));server.start();
  UUID good=PrimeClient.offlineId("GoodOffline"),bad=PrimeClient.offlineId("BadOffline");try(var p=new PrimeClient(ProviderSafetyTest.base(server),n->{throw new AssertionError();})){p.identify(good,"GoodOffline");p.identify(bad,"BadOffline");p.request(good);p.request(bad);ProviderSafetyTest.await(()->p.lookup(bad).failed());assertEquals("HT3",p.tier(good,"sword").orElseThrow());assertTrue(p.resolved(good));assertEquals(0,p.retryAtMillis());}finally{server.stop(0);}
 }
 @Test void foregroundPromotionPreservesAnInflightLookupAfterLeavingTab()throws Exception{
  var server=primeServer(Map.of(),new AtomicInteger());var slow=new CompletableFuture<MinecraftIdentityResolver.Identity>();UUID id=UUID.randomUUID();
  try(var p=new PrimeClient(ProviderSafetyTest.base(server),n->slow)){
   p.identify(id,"PromotedA");p.request(id);ProviderSafetyTest.await(()->p.lookup(id).phase()==PlayerLookup.Phase.FETCHING);Thread.sleep(100);p.requestForeground(id);p.retainPlayers(Set.of());slow.complete(new MinecraftIdentityResolver.Identity(id,"PromotedA"));ProviderSafetyTest.await(()->p.resolved(id));assertEquals("HT3",p.tier(id,"sword").orElseThrow());
  }finally{server.stop(0);}
 }
 @Test void errorsDistinguishPlayerRejectionRateLimitAndServiceFailure(){
  assertTrue(ProviderStatus.http(422).reason().startsWith("Player request rejected"));assertTrue(ProviderStatus.http(429).reason().startsWith("Rate limited"));assertTrue(ProviderStatus.http(503).reason().contains("503"));assertEquals("Request timed out",ProviderStatus.failure(new CompletionException(new java.net.http.HttpTimeoutException("timeout"))).reason());assertEquals("Invalid API response",ProviderStatus.failure(new JsonSyntaxException("bad body")).reason());assertEquals("Minecraft account service rate limited",ProviderStatus.failure(new IllegalStateException("Minecraft account service rate limited")).reason());
 }
 private static String player(String name,String platform){return "{\"username\":\""+name+"\",\"platform\":\""+platform+"\",\"tiers\":[{\"gamemode\":\"sword\",\"tier\":\"HT3\"}]}";}
 private static HttpServer primeServer(Map<String,String> platforms,AtomicInteger calls)throws Exception{
  var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/",e->{calls.incrementAndGet();String query=URLDecoder.decode(e.getRequestURI().getRawQuery(),StandardCharsets.UTF_8).substring(6);List<String> items=new ArrayList<>();for(String name:query.split(","))items.add(player(name,platforms.getOrDefault(name,"premium")));ProviderSafetyTest.respond(e,200,"{\"count\":"+items.size()+",\"items\":["+String.join(",",items)+"],\"missing\":[]}");});server.start();return server;
 }
 @Test void offlineFallbackIsPrimeOnlyAndConnectionScoped()throws Exception{
  var calls=new AtomicInteger();var server=primeServer(Map.of("OfflineA","cracked"),calls);UUID id=PrimeClient.offlineId("OfflineA");
  try(var prime=new PrimeClient(ProviderSafetyTest.base(server),n->{throw new AssertionError("Known offline UUID needs no Mojang lookup");});var other=new AdditionalProvider("pvptiers",ProviderSafetyTest.base(server),System::currentTimeMillis)){
   prime.identify(id,"OfflineA");prime.request(id);ProviderSafetyTest.await(()->prime.resolved(id));assertEquals("HT3",prime.tier(id,"sword").orElseThrow());assertTrue(prime.usernameOnly(id));assertFalse(other.accepts(id));other.request(id);Thread.sleep(100);assertEquals(1,calls.get());prime.disconnect();assertTrue(prime.tier(id,"sword").isEmpty());assertFalse(prime.usernameOnly(id));
  }finally{server.stop(0);}
 }
 @Test void onlyDefiniteAccountAbsenceAllowsFallback()throws Exception{
  var calls=new AtomicInteger();var server=primeServer(Map.of("AbsentA","cracked","TimeoutA","cracked","MismatchA","premium","BedrockA","bedrock"),calls);
  Map<String,UUID> ids=new HashMap<>();for(String name:List.of("AbsentA","TimeoutA","MismatchA","BedrockA"))ids.put(name,UUID.randomUUID());
  try(var p=new PrimeClient(ProviderSafetyTest.base(server),n->n.equals("AbsentA")?CompletableFuture.failedFuture(new MinecraftIdentityResolver.AccountNotFound()):n.equals("TimeoutA")?CompletableFuture.failedFuture(new java.net.http.HttpTimeoutException("fixture timeout")):CompletableFuture.completedFuture(new MinecraftIdentityResolver.Identity(UUID.randomUUID(),n)))){
   ids.forEach((n,id)->{p.identify(id,n);p.request(id);});ProviderSafetyTest.await(()->p.lookup(ids.get("TimeoutA")).failed());ProviderSafetyTest.await(()->p.resolved(ids.get("AbsentA")));assertTrue(p.usernameOnly(ids.get("AbsentA")));assertTrue(p.lookup(ids.get("MismatchA")).failed());assertFalse(p.usernameOnly(ids.get("MismatchA")));assertTrue(p.tier(ids.get("TimeoutA"),"sword").isEmpty());assertTrue(p.tier(ids.get("BedrockA"),"sword").isEmpty());assertEquals(1,calls.get());
  }finally{server.stop(0);}
 }
 @Test void slowIdentityDoesNotHoldOtherResultsOrSurviveDisconnect()throws Exception{
  var calls=new AtomicInteger();var server=primeServer(Map.of(),calls);var slow=new CompletableFuture<MinecraftIdentityResolver.Identity>();UUID a=UUID.randomUUID(),b=UUID.randomUUID();
  try(var p=new PrimeClient(ProviderSafetyTest.base(server),n->n.equals("SlowA")?slow:CompletableFuture.completedFuture(new MinecraftIdentityResolver.Identity(b,n)))){
   p.identify(a,"SlowA");p.identify(b,"FastB");p.request(a);p.request(b);ProviderSafetyTest.await(()->p.resolved(b));assertFalse(p.resolved(a));assertEquals("HT3",p.tier(b,"sword").orElseThrow());assertEquals(PlayerLookup.Phase.FETCHING,p.lookup(a).phase());p.disconnect();slow.complete(new MinecraftIdentityResolver.Identity(a,"SlowA"));Thread.sleep(100);assertFalse(p.resolved(a));assertTrue(p.resolved(b));assertEquals(1,calls.get());
  }finally{server.stop(0);}
 }
 @Test void departedBackgroundPlayersAreRemovedBeforeBatchButForegroundRemains()throws Exception{
  var calls=new AtomicInteger();List<String> sent=new CopyOnWriteArrayList<>();var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/",e->{calls.incrementAndGet();var ids=JsonParser.parseString(new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("uuids");var players=new JsonObject();for(var id:ids){sent.add(id.getAsString());players.add(id.getAsString(),new JsonObject());}ProviderSafetyTest.respond(e,200,"{\"schemaVersion\":1,\"cacheSeconds\":60,\"players\":"+players+"}");});server.start();
  UUID a=UUID.randomUUID(),b=UUID.randomUUID();try(var p=new CollapseClient(ProviderSafetyTest.base(server))){p.request(a);p.requestForeground(b);p.retainPlayers(Set.of());ProviderSafetyTest.await(()->p.resolved(b));assertEquals(List.of(b.toString().replace("-","")),sent);assertFalse(p.resolved(a));assertEquals(1,calls.get());}finally{server.stop(0);}
 }
 @Test void queuedProvidersDropDepartedWorkWithoutDroppingForeground()throws Exception{
  List<UUID> sent=new CopyOnWriteArrayList<>();var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);var entered=new CountDownLatch(1);var release=new CountDownLatch(1);UUID a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
  server.createContext("/",e->{UUID id=UUID.fromString(e.getRequestURI().getPath().substring(1));sent.add(id);if(id.equals(a)){entered.countDown();try{release.await(3,TimeUnit.SECONDS);}catch(InterruptedException ex){Thread.currentThread().interrupt();}}ProviderSafetyTest.respond(e,200,ProviderSafetyTest.profile(id));});server.start();
  try(var p=new AdditionalProvider("pvptiers",ProviderSafetyTest.base(server),System::currentTimeMillis)){p.request(a);assertTrue(entered.await(3,TimeUnit.SECONDS));p.request(b);p.requestForeground(c);p.retainPlayers(Set.of());release.countDown();ProviderSafetyTest.await(()->p.resolved(c));assertEquals(List.of(a,c),sent);}finally{release.countDown();server.stop(0);}
 }
 @Test void recoveryProbesOnePlayerBeforeReleasingTheBatchBacklog()throws Exception{
  List<Integer> sizes=new CopyOnWriteArrayList<>();var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
  server.createContext("/",e->{var ids=JsonParser.parseString(new String(e.getRequestBody().readAllBytes(),StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("uuids");sizes.add(ids.size());if(sizes.size()==1){ProviderSafetyTest.respond(e,503,"{}");return;}var players=new JsonObject();for(var id:ids)players.add(id.getAsString(),new JsonObject());ProviderSafetyTest.respond(e,200,"{\"schemaVersion\":1,\"cacheSeconds\":60,\"players\":"+players+"}");});server.start();
  var ids=List.of(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID());try(var p=new CollapseClient(ProviderSafetyTest.base(server))){ids.forEach(p::request);ProviderSafetyTest.await(()->p.lookup(ids.getFirst()).failed());var retry=BatchedRankingProvider.class.getDeclaredField("retryAt");retry.setAccessible(true);retry.setLong(p,0);var failures=BatchedRankingProvider.class.getDeclaredField("failures");failures.setAccessible(true);((Map<?,?>)failures.get(p)).clear();ids.forEach(p::request);ProviderSafetyTest.await(()->ids.stream().allMatch(p::resolved));assertEquals(List.of(3,1,2),sizes);}finally{server.stop(0);}
 }
 @Test void largeServerSchedulerSpreadsRefreshesAndAvoidsRepeatedProviderScans(){
  var clock=new AtomicLong(1_000_000);var calls=new AtomicInteger();var requests=new HashMap<UUID,Long>();var payloadBytes=new AtomicLong();
  RankingProvider provider=new RankingProvider(){public String id(){return "fixture";}public Optional<String> tier(UUID id,String mode){return Optional.empty();}public void request(UUID id){calls.incrementAndGet();requests.put(id,clock.get());payloadBytes.addAndGet(100);}public long nextBackgroundAt(UUID id,boolean near,long now){return requests.getOrDefault(id,now)+(near?300_000:900_000);}public String status(){return "Connected";}public void clear(){}public void close(){}};
  var registry=new ProviderRegistry(List.of(provider));var scheduler=new RefreshScheduler(clock::get,42);List<RefreshScheduler.Player> players=new ArrayList<>();for(int i=0;i<500;i++)players.add(new RefreshScheduler.Player(new UUID(0x4000L,0x8000000000000000L|i),"Player"+i,i<50));
  Set<Integer> refreshCounts=new HashSet<>();for(int tick=0;tick<320;tick++){int before=calls.get();scheduler.reconcile(Set.of("fixture"),players,registry);if(tick>=300)refreshCounts.add(calls.get()-before);clock.addAndGet(1000);}
  assertEquals(550,calls.get());assertEquals(55000,payloadBytes.get());assertEquals(500,scheduler.size());assertTrue(refreshCounts.size()>1);assertTrue(calls.get()<500*320/100);
  scheduler.reconcile(Set.of("fixture"),players.subList(0,250),registry);assertEquals(250,scheduler.size());scheduler.reconcile(Set.of(),players,registry);assertEquals(0,scheduler.size());
 }
}
