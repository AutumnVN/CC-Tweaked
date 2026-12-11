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
import java.util.UUID;

public class SpeakerStopClientMessage implements NetworkMessage
{
    private UUID source;

    public SpeakerStopClientMessage()
    {
    }

    public SpeakerStopClientMessage( UUID source )
    {
        this.source = source;
    }

    @Override
    public void toBytes( @Nonnull PacketBuffer buf )
    {
        buf.writeUniqueId( source );
    }

    @Override
    public void fromBytes( @Nonnull PacketBuffer buf )
    {
        source = buf.readUniqueId();
    }

    @Override
    @SideOnly( Side.CLIENT )
    public void handle( MessageContext context )
    {
        SpeakerManager.stopSound( source );
    }
}
