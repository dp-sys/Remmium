package com.remmium

import java.io.*

object RuleCache {
    private const val VERSION = 1
    private fun DataOutputStream.strings(values: Set<String>) {
        writeInt(values.size); values.forEach { writeUTF(it) }
    }
    private fun DataInputStream.strings(): Set<String> = List(readInt().also { require(it in 0..100_000) }) { readUTF() }.toSet()
    private fun DataOutputStream.constraint(value: DomainConstraint) { strings(value.include); strings(value.exclude) }
    private fun DataInputStream.constraint() = DomainConstraint(strings(), strings())

    fun write(file: File, rules: CompiledRules) {
        val temp = File(file.parentFile, file.name + ".${android.os.Process.myPid()}.tmp")
        DataOutputStream(BufferedOutputStream(temp.outputStream())).use { output ->
            output.writeInt(VERSION); output.writeInt(rules.network.size)
            rules.network.forEach { rule ->
                output.writeBoolean(rule.exception); output.writeUTF(rule.expression); output.writeBoolean(rule.caseSensitive)
                output.writeUTF(rule.domainKey); output.writeUTF(rule.token); output.constraint(rule.domains)
                output.strings(rule.includeTypes); output.strings(rule.excludeTypes); output.writeInt(rule.thirdParty)
            }
            output.writeInt(rules.cosmetic.size)
            rules.cosmetic.forEach { output.writeUTF(it.selector); output.constraint(it.domains); output.writeBoolean(it.exception) }
        }
        try { java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE) }
        catch (_: java.nio.file.AtomicMoveNotSupportedException) { java.nio.file.Files.move(temp.toPath(), file.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING) }
    }

    fun read(file: File): CompiledRules = DataInputStream(BufferedInputStream(file.inputStream())).use { input ->
        check(input.readInt() == VERSION)
        val network = List(input.readInt().also { require(it in 0..500_000) }) {
            NetworkRule(input.readBoolean(), input.readUTF(), input.readBoolean(), input.readUTF(), input.readUTF(),
                input.constraint(), input.strings(), input.strings(), input.readInt())
        }
        val cosmetic = List(input.readInt().also { require(it in 0..500_000) }) {
            CosmeticRule(input.readUTF(), input.constraint(), input.readBoolean())
        }
        CompiledRules(network, cosmetic)
    }
}
