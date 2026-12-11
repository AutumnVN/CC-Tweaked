/*
 * This file is part of ComputerCraft - http://www.computercraft.info
 * Copyright Daniel Ratcliffe, 2011-2020. Do not distribute without permission.
 * Send enquiries to dratcliffe@gmail.com
 */
package dan200.computercraft.shared.peripheral.speaker;

import dan200.computercraft.ComputerCraft;
import dan200.computercraft.api.lua.ArgumentHelper;
import dan200.computercraft.api.lua.ILuaContext;
import dan200.computercraft.api.lua.LuaException;
import dan200.computercraft.api.peripheral.IComputerAccess;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.shared.network.NetworkHandler;
import dan200.computercraft.shared.network.client.SpeakerAudioClientMessage;
import dan200.computercraft.shared.network.client.SpeakerStopClientMessage;
import net.minecraft.network.play.server.SPacketCustomSound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.SoundCategory;
import net.minecraft.util.SoundEvent;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.NetworkRegistry;

import javax.annotation.Nonnull;
import java.nio.ByteBuffer;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static dan200.computercraft.api.lua.ArgumentHelper.getString;
import static dan200.computercraft.api.lua.ArgumentHelper.optFiniteDouble;

public abstract class SpeakerPeripheral implements IPeripheral
{
    public static final int SAMPLE_RATE = 48000;

    private final UUID m_source = UUID.randomUUID();
    private final Set<IComputerAccess> m_computers = new HashSet<>();

    private long m_clock = 0;
    private long m_lastPlayTime = 0;
    private final AtomicInteger m_notesThisTick = new AtomicInteger();

    private final Object m_lock = new Object();
    private boolean m_shouldStop;
    private volatile DfpwmState m_dfpwmState;

    public void update()
    {
        m_clock++;
        m_notesThisTick.set( 0 );

        boolean shouldStop;
        DfpwmState state;
        synchronized( m_lock )
        {
            shouldStop = m_shouldStop;
            m_shouldStop = false;
            state = m_dfpwmState;
            if( shouldStop ) state = m_dfpwmState = null;
        }

        World world = getWorld();
        if( !shouldStop && state == null ) return;

        Vec3d pos = getPosition();
        if( world == null || pos == null ) return;

        if( shouldStop )
        {
            NetworkHandler.sendToAllPlayers( new SpeakerStopClientMessage( m_source ) );
            return;
        }

        long now = System.nanoTime();
        if( !state.shouldSendPending( now ) ) return;

        float volume = state.getVolume();
        ByteBuffer audio = state.pullPending( now );
        NetworkHandler.sendToAllAround(
            new SpeakerAudioClientMessage( m_source, world.provider.getDimension(), pos.x, pos.y, pos.z, volume, audio ),
            new NetworkRegistry.TargetPoint( world.provider.getDimension(), pos.x, pos.y, pos.z, volume * 16 )
        );
        m_lastPlayTime = m_clock;

        synchronized( m_computers )
        {
            for( IComputerAccess computer : m_computers )
            {
                computer.queueEvent( "speaker_audio_empty", new Object[] { computer.getAttachmentName() } );
            }
        }
    }

    public abstract World getWorld();

    public Vec3d getPosition()
    {
        // FIXME: Should be abstract, but we need this for Plethora compat. We'll
        //  be able to change this in a few versions as we implement both there.
        BlockPos pos = getPos();
        return new Vec3d( pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5 );
    }

    @Deprecated
    public BlockPos getPos()
    {
        return new BlockPos( getPosition() );
    }

    @Nonnull
    public UUID getSource()
    {
        return m_source;
    }

    public boolean madeSound( long ticks )
    {
        DfpwmState state = m_dfpwmState;
        return m_clock - m_lastPlayTime <= ticks || (state != null && state.isPlaying());
    }

    @Nonnull
    @Override
    public String getType()
    {
        return "speaker";
    }

    @Nonnull
    @Override
    public String[] getMethodNames()
    {
        return new String[] {
            "playSound",
            "playNote",
            "playAudio",
            "stop",
        };
    }

    @Override
    public Object[] callMethod( @Nonnull IComputerAccess computerAccess, @Nonnull ILuaContext context, int methodIndex, @Nonnull Object[] args ) throws LuaException
    {
        switch( methodIndex )
        {
            case 0: // playSound
            {
                String name = getString( args, 0 );
                float volume = (float) optFiniteDouble( args, 1, 1.0 );
                float pitch = (float) optFiniteDouble( args, 2, 1.0 );

                synchronized( m_lock )
                {
                    if( m_dfpwmState != null && m_dfpwmState.isPlaying() ) return new Object[] { false };
                    m_dfpwmState = null;
                }

                return new Object[] { playSound( context, name, volume, pitch, false ) };
            }

            case 1: // playNote
                return playNote( args, context );

            case 2:
                return new Object[] { playAudio( args ) };

            case 3:
                stop();
                return null;

            default:
                throw new IllegalStateException( "Method index out of range!" );
        }
    }

    @Nonnull
    private synchronized Object[] playNote( Object[] arguments, ILuaContext context ) throws LuaException
    {
        String name = getString( arguments, 0 );
        float volume = (float) optFiniteDouble( arguments, 1, 1.0 );
        float pitch = (float) optFiniteDouble( arguments, 2, 1.0 );

        String noteName = "block.note." + name;

        // Check if the note exists
        if( !SoundEvent.REGISTRY.containsKey( new ResourceLocation( noteName ) ) )
        {
            throw new LuaException( "Invalid instrument, \"" + name + "\"!" );
        }

        // If the resource location for note block notes changes, this method call will need to be updated
        boolean success = playSound( context, noteName, volume, (float) Math.pow( 2.0, (pitch - 12.0) / 12.0 ), true );

        if( success ) m_notesThisTick.incrementAndGet();
        return new Object[] { success };
    }

    private synchronized boolean playSound( ILuaContext context, String name, float volume, float pitch, boolean isNote ) throws LuaException
    {
        if( m_clock - m_lastPlayTime < TileSpeaker.MIN_TICKS_BETWEEN_SOUNDS &&
            (!isNote || m_clock - m_lastPlayTime != 0 || m_notesThisTick.get() >= ComputerCraft.maxNotesPerTick) )
        {
            // Rate limiting occurs when we've already played a sound within the last tick, or we've
            // played more notes than allowable within the current tick.
            return false;
        }

        World world = getWorld();
        Vec3d pos = getPosition();
        if( world == null || pos == null ) return false;

        context.issueMainThreadTask( () -> {
            MinecraftServer server = world.getMinecraftServer();
            if( server == null ) return null;

            float adjVolume = Math.min( volume, 3.0f );
            server.getPlayerList().sendToAllNearExcept(
                null, pos.x, pos.y, pos.z, adjVolume > 1.0f ? 16 * adjVolume : 16.0, world.provider.getDimension(),
                new SPacketCustomSound( name, SoundCategory.RECORDS, pos.x, pos.y, pos.z, adjVolume, pitch )
            );
            return null;
        } );

        m_lastPlayTime = m_clock;
        return true;
    }

    private synchronized boolean playAudio( Object[] arguments ) throws LuaException
    {
        Object value = arguments.length > 0 ? arguments[0] : null;
        if( !(value instanceof Map) ) throw ArgumentHelper.badArgumentOf( 0, "table", value );

        Map<?, ?> audio = (Map<?, ?>) value;
        Double volume = arguments.length > 1 && arguments[1] != null ? ArgumentHelper.getFiniteDouble( arguments, 1 ) : null;

        int length = getAudioLength( audio );
        if( length <= 0 ) throw new LuaException( "Cannot play empty audio" );
        if( length > 128 * 1024 ) throw new LuaException( "Audio data is too large" );

        DfpwmState state;
        synchronized( m_lock )
        {
            if( m_dfpwmState == null || !m_dfpwmState.isPlaying() ) m_dfpwmState = new DfpwmState();
            state = m_dfpwmState;
        }

        return state.pushBuffer( audio, length, volume );
    }

    private static int getAudioLength( Map<?, ?> table )
    {
        int length = 0;
        for( Object key : table.keySet() )
        {
            if( !(key instanceof Number) ) continue;

            double value = ((Number) key).doubleValue();
            int index = (int) value;
            if( index != value || index <= 0 ) continue;
            if( index > length ) length = index;
        }
        return length;
    }

    public void stop()
    {
        synchronized( m_lock )
        {
            m_shouldStop = true;
        }
    }

    static double clampVolume( double volume )
    {
        return MathHelper.clamp( volume, 0, 3 );
    }

    @Override
    public void attach( @Nonnull IComputerAccess computer )
    {
        synchronized( m_computers )
        {
            m_computers.add( computer );
        }
    }

    @Override
    public void detach( @Nonnull IComputerAccess computer )
    {
        synchronized( m_computers )
        {
            m_computers.remove( computer );
        }
    }
}
