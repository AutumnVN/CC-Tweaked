/*
 * This file is part of ComputerCraft - http://www.computercraft.info
 * Copyright Daniel Ratcliffe, 2011-2020. Do not distribute without permission.
 * Send enquiries to dratcliffe@gmail.com
 */
package dan200.computercraft.shared.network.client;

import dan200.computercraft.client.sound.SpeakerManager;
import dan200.computercraft.shared.network.NetworkMessage;
import net.minecraft.network.PacketBuffer;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nonnull;
import java.nio.ByteBuffer;
import java.util.UUID;

public class SpeakerAudioClientMessage implements NetworkMessage
{
    private UUID source;
    private int dimension;
    private double x;
    private double y;
    private double z;
    private float volume;
    private byte[] audio;

    public SpeakerAudioClientMessage()
    {
    }

    public SpeakerAudioClientMessage( UUID source, int dimension, double x, double y, double z, float volume, ByteBuffer audio )
    {
        this.source = source;
        this.dimension = dimension;
        this.x = x;
        this.y = y;
        this.z = z;
        this.volume = volume;

        this.audio = new byte[audio.remaining()];
        audio.duplicate().get( this.audio );
    }

    @Override
    public void toBytes( @Nonnull PacketBuffer buf )
    {
        buf.writeUniqueId( source );
        buf.writeInt( dimension );
        buf.writeDouble( x );
        buf.writeDouble( y );
        buf.writeDouble( z );
        buf.writeFloat( volume );
        buf.writeByteArray( audio );
    }

    @Override
    public void fromBytes( @Nonnull PacketBuffer buf )
    {
        source = buf.readUniqueId();
        dimension = buf.readInt();
        x = buf.readDouble();
        y = buf.readDouble();
        z = buf.readDouble();
        volume = buf.readFloat();
        audio = buf.readByteArray();
    }

    @Override
    @SideOnly( Side.CLIENT )
    public void handle( MessageContext context )
    {
        SpeakerManager.pushAudio( source, dimension, x, y, z, volume, audio );
    }
}
