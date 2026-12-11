/*
 * This file is part of ComputerCraft - http://www.computercraft.info
 * Copyright Daniel Ratcliffe, 2011-2020. Do not distribute without permission.
 * Send enquiries to dratcliffe@gmail.com
 */
package dan200.computercraft.shared.peripheral.speaker;

import dan200.computercraft.api.lua.LuaException;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static dan200.computercraft.shared.peripheral.speaker.SpeakerPeripheral.SAMPLE_RATE;

class DfpwmState
{
    private static final long SECOND = TimeUnit.SECONDS.toNanos( 1 );
    private static final long CLIENT_BUFFER = (long) (SECOND * 0.5);

    private static final int PREC = 10;

    private int charge = 0;
    private int strength = 0;
    private boolean previousBit = false;

    private boolean unplayed = true;
    private long clientEndTime = System.nanoTime();
    private float pendingVolume = 1.0f;
    private ByteBuffer pendingAudio;

    synchronized boolean pushBuffer( Map<?, ?> table, int size, Double volume ) throws LuaException
    {
        if( pendingAudio != null ) return false;

        int outSize = size / 8;
        ByteBuffer buffer = ByteBuffer.allocate( outSize );

        for( int i = 0; i < outSize; i++ )
        {
            int thisByte = 0;
            for( int j = 1; j <= 8; j++ )
            {
                int index = i * 8 + j;
                Object value = table.get( (double) index );
                if( !(value instanceof Number) )
                {
                    throw new LuaException( "table item #" + index + " must be a number" );
                }

                int level = (int) Math.floor( ((Number) value).doubleValue() );
                if( level < -128 || level > 127 )
                {
                    throw new LuaException( "table item #" + index + " must be between -128 and 127" );
                }

                boolean currentBit = level > charge || (level == charge && charge == 127);
                int target = currentBit ? 127 : -128;

                int nextCharge = charge + ((strength * (target - charge) + (1 << (PREC - 1))) >> PREC);
                if( nextCharge == charge && nextCharge != target ) nextCharge += currentBit ? 1 : -1;

                int z = currentBit == previousBit ? (1 << PREC) - 1 : 0;

                int nextStrength = strength;
                if( strength != z ) nextStrength += currentBit == previousBit ? 1 : -1;
                if( nextStrength < 2 << (PREC - 8) ) nextStrength = 2 << (PREC - 8);

                charge = nextCharge;
                strength = nextStrength;
                previousBit = currentBit;

                thisByte = (thisByte >> 1) + (currentBit ? 128 : 0);
            }

            buffer.put( (byte) thisByte );
        }

        buffer.flip();

        pendingAudio = buffer;
        pendingVolume = volume == null ? pendingVolume : (float) SpeakerPeripheral.clampVolume( volume );
        return true;
    }

    synchronized boolean shouldSendPending( long now )
    {
        return pendingAudio != null && now >= clientEndTime - CLIENT_BUFFER;
    }

    synchronized ByteBuffer pullPending( long now )
    {
        ByteBuffer audio = pendingAudio;
        pendingAudio = null;
        clientEndTime = Math.max( now, clientEndTime ) + (audio.remaining() * SECOND * 8 / SAMPLE_RATE);
        unplayed = false;
        return audio;
    }

    synchronized boolean isPlaying()
    {
        return unplayed || clientEndTime >= System.nanoTime();
    }

    synchronized float getVolume()
    {
        return pendingVolume;
    }
}
