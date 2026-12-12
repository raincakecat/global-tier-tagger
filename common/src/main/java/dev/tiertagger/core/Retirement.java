package dev.tiertagger.core;
import com.google.gson.*;
import java.util.*;
/** Retirement comes only from explicit provider flags, never bans or missing ranks. */
public final class Retirement {
 private Retirement(){}
 public static boolean marked(JsonObject row){for(String key:List.of("retired","isRetired","is_retired","fullRetired","full_retired")){JsonElement e=row.get(key);if(e!=null&&e.isJsonPrimitive()&&e.getAsJsonPrimitive().isBoolean()&&e.getAsBoolean())return true;}return false;}
 public static String label(String tier,boolean retired){return retired&&!tier.startsWith("R")?"R"+tier:tier;}
 public static Map<String,String> apply(Map<String,String> ranks,JsonObject root){
  Map<String,String> out=new HashMap<>(ranks);Set<String> modes=new HashSet<>();collect(root,null,modes,0);
  boolean all=marked(root);out.replaceAll((mode,tier)->label(tier,all||modes.contains(mode)));return Map.copyOf(out);
 }
 private static String canonical(String raw){if(raw.equalsIgnoreCase("neth"))return "nethpot";if(raw.equalsIgnoreCase("mace-spear"))return "spear-mace";if(raw.equalsIgnoreCase("nethertite"))return "nethpot";return ProviderParsers.mode(raw);}
 private static void collect(JsonElement value,String context,Set<String> retired,int depth){
  if(value==null||value.isJsonNull()||depth>12)return;
  if(value.isJsonArray()){for(JsonElement row:value.getAsJsonArray())collect(row,context,retired,depth+1);return;}
  if(!value.isJsonObject())return;JsonObject row=value.getAsJsonObject();String mode=context;
  JsonElement raw=row.get("gamemode");if(raw==null)raw=row.get("gameMode");
  if(raw!=null&&raw.isJsonPrimitive())mode=canonical(raw.getAsString());
  else if(raw!=null&&raw.isJsonObject()&&raw.getAsJsonObject().has("name"))mode=canonical(raw.getAsJsonObject().get("name").getAsString());
  if(mode!=null&&marked(row))retired.add(mode);
  for(String key:List.of("retiredByGamemode","retired_by_gamemode")){JsonElement map=row.get(key);if(map!=null&&map.isJsonObject())for(var e:map.getAsJsonObject().entrySet())if(e.getValue().isJsonPrimitive()&&e.getValue().getAsJsonPrimitive().isBoolean()&&e.getValue().getAsBoolean())retired.add(ProviderParsers.mode(e.getKey()));}
  for(var e:row.entrySet()){String candidate=ProviderParsers.mode(e.getKey());collect(e.getValue(),GameModes.ALL.contains(candidate)?candidate:mode,retired,depth+1);}
 }
}
