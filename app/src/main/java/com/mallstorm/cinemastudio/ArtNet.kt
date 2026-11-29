package com.mallstorm.cinemastudio

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Art-Net 4 ArtDmx, unicast UDP 6454. Universe is zero-based; DMX addresses are one-based. */
internal fun artDmx(universe:Int,levels:ByteArray,sequence:Int=0):ByteArray {
    require(universe in 0..32767 && levels.size in 2..512 && levels.size%2==0)
    val packet=ByteArray(18+levels.size)
    "Art-Net\u0000".toByteArray(Charsets.US_ASCII).copyInto(packet)
    packet[8]=0;packet[9]=0x50;packet[10]=0;packet[11]=14
    packet[12]=(sequence and 255).toByte();packet[14]=(universe and 255).toByte();packet[15]=(universe shr 8).toByte()
    packet[16]=(levels.size shr 8).toByte();packet[17]=levels.size.toByte()
    levels.copyInto(packet,18)
    return packet
}
internal fun artPoll(universe:Int):ByteArray {
    require(universe in 0..32767)
    return ByteArray(22).also {packet->
        "Art-Net\u0000".toByteArray(Charsets.US_ASCII).copyInto(packet)
        packet[9]=0x20;packet[11]=14;packet[12]=0x20
        packet[14]=(universe shr 8).toByte();packet[15]=universe.toByte()
        packet[16]=packet[14];packet[17]=packet[15]
    }
}
internal fun subscribesArtDmx(packet:ByteArray,length:Int,universe:Int):Boolean {
    if(length<207 || packet.size<length || !packet.copyOfRange(0,8).contentEquals("Art-Net\u0000".toByteArray()) ||
        packet[8].toInt()!=0 || packet[9].toInt()!=0x21)return false
    val base=((packet[18].toInt() and 127) shl 8) or ((packet[19].toInt() and 15) shl 4)
    return (0..3).any {index->
        val type=packet[174+index].toInt() and 255
        type and 128!=0 && type and 63==0 && packet[182+index].toInt() and 1==0 &&
            base or (packet[190+index].toInt() and 15)==universe
    }
}
@Synchronized
internal fun sendArtDmx(host:String,universe:Int,levels:ByteArray) {
    val octets=host.trim().split('.')
    require(octets.size==4 && octets.all {it.toIntOrNull() in 0..255}){uiText(R.string.ui_73fb03046f76)}
    val address=InetAddress.getByName(host.trim())
    DatagramSocket(null).use {socket->
        socket.reuseAddress=true
        socket.bind(java.net.InetSocketAddress(6454))
        socket.soTimeout=500
        val poll=artPoll(universe)
        socket.send(DatagramPacket(poll,poll.size,address,6454))
        val deadline=System.nanoTime()+3_000_000_000L
        var subscribed=false
        while(!subscribed && System.nanoTime()<deadline) {
            val reply=DatagramPacket(ByteArray(1024),1024)
            try {
                socket.receive(reply)
                subscribed=reply.address==address && subscribesArtDmx(reply.data,reply.length,universe)
            }catch(_:java.net.SocketTimeoutException){ /* Continue until the poll deadline. */ }
        }
        require(subscribed){uiText(R.string.ui_391962b9cba0)}
        val packet=artDmx(universe,levels)
        socket.send(DatagramPacket(packet,packet.size,address,6454))
    }
}
