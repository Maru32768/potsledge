package dev.marulabs.potsledge.gametest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.level.GameType;

import java.util.UUID;

final class TestPlayers {
    private TestPlayers() {
    }

    static ServerPlayer spawn(GameTestHelper helper) {
        return spawn(helper, GameType.SURVIVAL);
    }

    static ServerPlayer spawn(GameTestHelper helper, GameType gameType) {
        return connect(helper, gameType).player();
    }

    record Session(ServerPlayer player, EmbeddedChannel channel) {
    }

    static Session connect(GameTestHelper helper, GameType gameType) {
        var level = helper.getLevel();
        var server = level.getServer();
        var profile = new GameProfile(UUID.randomUUID(), "test-mock-player");
        var cookie = CommonListenerCookie.createInitial(profile, false);
        var player = new ServerPlayer(server, level, profile, cookie.clientInformation());
        var connection = new Connection(PacketFlow.SERVERBOUND);
        var channel = new EmbeddedChannel(connection);
        server.getPlayerList()
              .placeNewPlayer(connection, player, cookie);
        player.setGameMode(gameType);
        return new Session(player, channel);
    }
}
