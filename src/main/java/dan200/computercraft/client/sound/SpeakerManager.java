/*
 * This file is part of ComputerCraft - http://www.computercraft.info
 * Copyright Daniel Ratcliffe, 2011-2020. Do not distribute without permission.
 * Send enquiries to dratcliffe@gmail.com
 */
package dan200.computercraft.client.sound;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@SideOnly( Side.CLIENT )
public final class SpeakerManager
{
    private static final Map<UUID, SpeakerInstance> sounds = new ConcurrentHashMap<>();

    private SpeakerManager()
    {
    }

    public static void pushAudio( UUID source, int dimension, double x, double y, double z, float volume, byte[] audio )
    {
        sounds.computeIfAbsent( source, key -> new SpeakerInstance() ).pushAudio( dimension, x, y, z, volume, audio );
    }

    public static void stopSound( UUID source )
    {
        SpeakerInstance sound = sounds.remove( source );
        if( sound != null ) sound.stop();
    }

    public static void tick()
    {
        for( SpeakerInstance sound : sounds.values() ) sound.tick();
    }

    public static void reset()
    {
        for( SpeakerInstance sound : sounds.values() ) sound.stop();
        sounds.clear();
    }
}
