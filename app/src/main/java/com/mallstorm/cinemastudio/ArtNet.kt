package com.mallstorm.cinemastudio

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress

/** Art-Net 4 ArtDmx, unicast UDP 6454. Universe is zero-based; DMX addresses are one-based. */
internal fun artDmx(universe:Int,levels:ByteArray,sequence:Int=1):ByteArray {
    require(universe in 0..32767 && levels.size in 2..512 && levels.size%2==0)
    val packet=ByteArray(18+levels.size)
    "Art-Net\u0000".toByteArray(Charsets.US_ASCII).copyInto(packet)
    packet[8]=0;packet[9]=0x50;packet[10]=0;packet[11]=14
    packet[12]=(sequence and 255).toByte();packet[14]=(universe and 255).toByte();packet[15]=(universe shr 8).toByte()
    packet[16]=(levels.size shr 8).toByte();packet[17]=levels.size.toByte()
    levels.copyInto(packet,18)
    return packet
}
internal fun sendArtDmx(host:String,universe:Int,dimmer:Int,cct:Int,power:Float,kelvin:Float) {
    require(dimmer in 1..512 && cct in 1..512 && dimmer!=cct){"Укажите два разных DMX-адреса 1–512"}
    val octets=host.trim().split('.')
    require(octets.size==4 && octets.all {it.toIntOrNull() in 0..255}){"Укажите IPv4-адрес Art-Net узла"}
    val data=ByteArray(512)
    data[dimmer-1]=(power.coerceIn(0f,100f)*2.55f).toInt().toByte()
    data[cct-1]=((kelvin.coerceIn(2700f,7500f)-2700)/4800*255).toInt().toByte()
    val packet=artDmx(universe,data)
    DatagramSocket().use {socket->socket.send(DatagramPacket(packet,packet.size,InetAddress.getByName(host.trim()),6454))}
}
