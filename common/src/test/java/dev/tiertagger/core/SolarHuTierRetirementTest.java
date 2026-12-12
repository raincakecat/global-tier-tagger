package dev.tiertagger.core;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class SolarHuTierRetirementTest {
 private static final UUID ID=ProviderSafetyTest.A;
 private static String hu(String flags){return "{\"tests\":[{\"player_uuid\":\""+ID+"\",\"gamemode\":\"sword\",\"rank\":\"LT3\"},{\"player_uuid\":\""+ID+"\",\"gamemode\":\"ogvanilla\",\"rank\":\"HT2\",\"retired\":true}],"+flags+"}";}
 @Test void solarRequiresMatchingVerifiedUuidAndKeepsActualModes(){
  String body="{\"data\":{\"minecraftUuid\":\""+ID+"\",\"verified\":true,\"tiers\":[{\"gamemode\":\"DIA_SMP\",\"tier\":\"LT3\"},{\"gamemode\":\"VANILLA\",\"tier\":\"HT2\",\"retired\":true}]}}";
  assertEquals(Map.of("diamond-smp","LT3","crystal","RHT2"),ProviderParsers.parse("solar",body,ID));
  assertThrows(IllegalArgumentException.class,()->ProviderParsers.parse("solar",body,UUID.randomUUID()));assertTrue(ProviderParsers.parse("solar",body.replace("\"verified\":true","\"verified\":false"),ID).isEmpty());
  assertThrows(RuntimeException.class,()->ProviderParsers.parse("solar",body.replace("minecraftUuid","unknown"),ID));assertThrows(IllegalArgumentException.class,()->ProviderParsers.parse("solar",body.replace("LT3","invalid"),ID));
 }
 @Test void huTierMatchesEveryRowAndUsesExplicitRetirementOnly(){
  String body=hu("\"banned\":true,\"fullRetired\":false");assertEquals(Map.of("sword","LT3","og-vanilla","RHT2"),ProviderParsers.parse("hutier",body,ID));
  assertThrows(IllegalArgumentException.class,()->ProviderParsers.parse("hutier",body.replace(ID.toString(),UUID.randomUUID().toString()),ID));
  assertEquals(Map.of("sword","RLT3","og-vanilla","RHT2"),ProviderParsers.parse("hutier",hu("\"fullRetired\":true"),ID));
  assertEquals("RLT3",ProviderParsers.parse("hutier",hu("\"retiredByGamemode\":{\"sword\":true}"),ID).get("sword"));
  assertTrue(ProviderParsers.parse("hutier","{\"tests\":[],\"fullRetired\":true}",ID).isEmpty());
 }
 @Test void commonRetirementDoesNotInventRanksOrDoublePrefix(){
  var original=Map.of("sword","RLT3","axe","HT2");assertEquals(Map.of("sword","RLT3","axe","RHT2"),Retirement.apply(original,JsonParser.parseString("{\"full_retired\":true}").getAsJsonObject()));
  assertEquals(original,Retirement.apply(original,JsonParser.parseString("{\"banned\":true,\"inactive\":true,\"rankings\":{\"pot\":{\"retired\":true}}}").getAsJsonObject()));
  for(String tier:List.of("HT1","LT2","MT3","HT4","LT5","ST6","A+"))assertEquals(TierColors.color(tier),TierColors.color("R"+tier));
 }
 @Test void explicitFlagsReachExistingProviderAdapters(){
  assertEquals("RHT3",ProviderParsers.parse("pvptiers","{\"uuid\":\""+ID+"\",\"rankings\":{\"vanilla\":{\"tier\":3,\"pos\":0,\"retired\":true}}}",ID).get("crystal"));
  assertEquals("RLT3",ProviderParsers.parse("nexus","{\"uuid\":\""+ID+"\",\"tier_id\":\"LT3\",\"retired\":true}",ID).get("crystal"));
  assertEquals("RHT2",SubTiersClient.parse("{\"uuid\":\""+ID+"\",\"rankings\":{\"minecart\":{\"tier\":2,\"pos\":0,\"retired\":true}}}",ID).get("minecart"));
  assertEquals("RA+",TierTestsClient.parse("{\"success\":true,\"data\":[{\"user\":{\"minecraftUUID\":\""+ID+"\"},\"gamemode\":{\"name\":\"NETH\"},\"tier\":\"A_PLUS\",\"retired\":true}]}",ID).get("nethpot"));
 }
 @Test void snapshotPrimeAndGuildRetirementKeepTheirIdentityRules(){
  assertEquals("RHT2",ProviderParsers.snapshot("nova","[{\"minecraftUuid\":\""+ID+"\",\"retired\":true,\"tiers\":{\"sword\":\"HT2\"}}]").get(ID).get("sword"));
  assertEquals("RHT2",ProviderParsers.parse("prestige","{\"uuid\":\""+ID+"\",\"players\":[{\"uuid\":\""+ID+"\",\"retired\":true,\"tiers\":{\"sword\":\"HT2\"}}]}",ID).get("sword"));
  assertEquals("RHT2",ProviderParsers.prime("{\"username\":\"Test\",\"platform\":\"premium\",\"tiers\":[{\"gamemode\":\"mace-spear\",\"tier\":\"HT2\",\"retired\":true}]}","Test").get("spear-mace"));
 }
 @Test void uuidBatchProtocolPreservesPrefixedRanksAndExplicitMetadata(){
  String key=ID.toString().replace("-","");String body="{\"schemaVersion\":1,\"cacheSeconds\":60,\"players\":{\""+key+"\":{\"sword\":\"RHT2\",\"axe\":\"LT3\",\"retired\":true}}}";
  assertEquals(Map.of("sword","RHT2","axe","RLT3"),LunarClient.decode(body,List.of(ID)).get(ID));
 }
 @Test void newProvidersAppearInPickerAndInfoWithTheirDiscords(){
  assertTrue(ProviderCatalog.find("solar").supported());assertTrue(ProviderCatalog.find("hutier").supported());assertEquals(19,ProviderCatalog.SUPPORTED.size());assertEquals(List.of("https://discord.gg/3r5SMVy73e"),ProviderCatalog.find("solar").discords());assertEquals(List.of("https://discord.gg/gSwEWP7D8F"),ProviderCatalog.find("hutier").discords());assertFalse(ProviderInformation.details("solar").isEmpty());assertFalse(ProviderInformation.details("hutier").isEmpty());
 }
}
