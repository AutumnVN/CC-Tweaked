/*
 * This file is part of ComputerCraft - http://www.computercraft.info
 * Copyright Daniel Ratcliffe, 2011-2020. Do not distribute without permission.
 * Send enquiries to dratcliffe@gmail.com
 */
package dan200.computercraft.client.sound;

import dan200.computercraft.ComputerCraft;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.TimeUnit;

@SideOnly( Side.CLIENT )
public class SpeakerInstance
{
    private static final int SAMPLE_RATE = 48000;
    private static final AudioFormat FORMAT = new AudioFormat( SAMPLE_RATE, 16, 1, true, false );

    private static final int PREC = 10;
    private static final int LPF_STRENGTH = 140;
    private static final long IDLE_TIMEOUT = TimeUnit.SECONDS.toNanos( 30 );

    private final Object m_lock = new Object();
    private final Queue<short[]> m_buffers = new ArrayDeque<>();

    private int m_charge;
    private int m_strength;
    private int m_lowPassCharge;
    private boolean m_previousBit;

    private volatile long m_lastAudio = System.nanoTime();

    private volatile int m_dimension = Integer.MIN_VALUE;
    private volatile double m_x;
    private volatile double m_y;
    private volatile double m_z;
    private volatile float m_volume = 1.0f;
    private volatile float m_gain = 1.0f;

    private volatile boolean m_stopped;
    private volatile SourceDataLine m_line;
    private Thread m_thread;

    void pushAudio( int dimension, double x, double y, double z, float volume, byte[] audio )
    {
        m_dimension = dimension;
        m_x = x;
        m_y = y;
        m_z = z;
        m_volume = volume;

        synchronized( m_lock )
        {
            m_buffers.add( decode( audio ) );
        }

        m_lastAudio = System.nanoTime();
        start();
    }

    private short[] decode( byte[] input )
    {
        short[] output = new short[input.length * 8];
        int out = 0;

        for( byte b : input )
        {
            int inputByte = b & 0xFF;
            for( int j = 0; j < 8; j++ )
            {
                boolean currentBit = (inputByte & 1) != 0;
                int target = currentBit ? 127 : -128;

                int nextCharge = m_charge + ((m_strength * (target - m_charge) + (1 << (PREC - 1))) >> PREC);
                if( nextCharge == m_charge && nextCharge != target ) nextCharge += currentBit ? 1 : -1;

                int z = currentBit == m_previousBit ? (1 << PREC) - 1 : 0;

                int nextStrength = m_strength;
                if( m_strength != z ) nextStrength += currentBit == m_previousBit ? 1 : -1;
                if( nextStrength < 2 << (PREC - 8) ) nextStrength = 2 << (PREC - 8);

                int chargeWithAntijerk = currentBit == m_previousBit
                    ? nextCharge
                    : (nextCharge + m_charge + 1) >> 1;

                m_lowPassCharge += ((chargeWithAntijerk - m_lowPassCharge) * LPF_STRENGTH + 0x80) >> 8;

                m_charge = nextCharge;
                m_strength = nextStrength;
                m_previousBit = currentBit;

                output[out++] = (short) ((byte) (m_lowPassCharge & 0xFF) << 8);
                inputByte >>= 1;
            }
        }

        return output;
    }

    private void start()
    {
        synchronized( this )
        {
            if( m_thread != null ) return;

            m_stopped = false;
            m_thread = new Thread( this::run, "CC speaker audio" );
            m_thread.setDaemon( true );
            m_thread.start();
        }
    }

    private void run()
    {
        try
        {
            SourceDataLine line = AudioSystem.getSourceDataLine( FORMAT );
            line.open( FORMAT );
            line.start();
            m_line = line;

            byte[] bytes = new byte[0];
            while( !m_stopped )
            {
                short[] buffer;
                synchronized( m_lock )
                {
                    buffer = m_buffers.poll();
                }

                if( buffer == null )
                {
                    if( System.nanoTime() - m_lastAudio > IDLE_TIMEOUT ) break;
                    Thread.sleep( 5 );
                    continue;
                }

                if( bytes.length < buffer.length * 2 ) bytes = new byte[buffer.length * 2];
                float gain = m_gain;
                for( int i = 0; i < buffer.length; i++ )
                {
                    int sample = (int) (buffer[i] * gain);
                    if( sample > 32767 ) sample = 32767;
                    if( sample < -32768 ) sample = -32768;

                    bytes[i * 2] = (byte) sample;
                    bytes[i * 2 + 1] = (byte) (sample >> 8);
                }

                line.write( bytes, 0, buffer.length * 2 );
            }

            line.stop();
            line.flush();
            line.close();
        }
        catch( LineUnavailableException | IllegalArgumentException e )
        {
            ComputerCraft.log.error( "Cannot open speaker audio line", e );
        }
        catch( InterruptedException ignored )
        {
        }
        catch( IllegalStateException ignored )
        {
        }
        finally
        {
            m_line = null;
            synchronized( this )
            {
                m_thread = null;
            }

            boolean restart;
            synchronized( m_lock )
            {
                restart = !m_stopped && !m_buffers.isEmpty();
            }
            if( restart ) start();
        }
    }

    void tick()
    {
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayerSP player = mc.player;
        if( player == null || mc.world == null || mc.world.provider.getDimension() != m_dimension )
        {
            m_gain = 0;
            return;
        }

        double distance = player.getDistance( m_x, m_y, m_z );
        double attenuation = 1.0 - distance / 16.0;
        if( attenuation < 0 ) attenuation = 0;

        m_gain = (float) (Math.min( m_volume, 1.0 ) * attenuation);
    }

    void stop()
    {
        m_stopped = true;
        synchronized( m_lock )
        {
            m_buffers.clear();

            m_charge = 0;
            m_strength = 0;
            m_lowPassCharge = 0;
            m_previousBit = false;
        }

        SourceDataLine line = m_line;
        if( line != null )
        {
            try
            {
                line.stop();
                line.flush();
                line.close();
            }
            catch( IllegalStateException ignored )
            {
            }
        }
    }
}
