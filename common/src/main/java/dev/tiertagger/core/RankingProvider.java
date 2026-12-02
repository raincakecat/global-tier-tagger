package dev.tiertagger.core;
import java.util.Optional;import java.util.UUID;
/** Provider-specific fetching and naming stay behind this shared interface. */
public interface RankingProvider extends AutoCloseable {
 String id();
 default long retryAtMillis(){return 0;}
 default long lastSuccessMillis(){return 0;}
 default void identify(UUID uuid,String name){}
 default boolean accepts(UUID id){return PlayerLookup.supported(id);}
 default boolean usernameOnly(UUID id){return false;}
 default void retainPlayers(java.util.Set<UUID> players){}
 default void disconnect(){suspend();}
 default long nextBackgroundAt(UUID id,boolean nearby,long now){var state=lookup(id);return state.failed()?Math.max(now+1000,state.retryAtMillis()):now+1000;}
 default boolean resolved(UUID player){return false;}
 default PlayerLookup lookup(UUID player){if(!accepts(player))return new PlayerLookup(PlayerLookup.Phase.SKIPPED,"Unsupported Minecraft UUID",0);return resolved(player)?PlayerLookup.of(PlayerLookup.Phase.READY):connection().state()==ProviderStatus.State.ERROR?new PlayerLookup(PlayerLookup.Phase.FAILED,connection().reason(),retryAtMillis()):PlayerLookup.of(PlayerLookup.Phase.NOT_REQUESTED);}
 Optional<String> tier(UUID player,String sharedMode);
 void request(UUID player);
 default void requestBackground(UUID player,boolean nearby){request(player);}
 default void suspend(){clear();}
 default void requestForeground(UUID player){request(player);}
 default void requestRetry(UUID player){request(player);}
 String status();
 default ProviderStatus connection(){return ProviderStatus.fromLegacy(status());}
 void clear();
 @Override void close();
}
