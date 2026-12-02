/*
 * xemantic-kotlin-introspection - Kotlin API introspection of the classpath, rendering LLM-friendly signatures
 * Copyright (C) 2026  Kazimierz Pogoda / Xemantic
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package com.xemantic.kotlin.introspection

import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.signature.SignatureReader
import org.objectweb.asm.signature.SignatureVisitor
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmType
import kotlin.metadata.KmTypeProjection
import kotlin.metadata.KmVariance

/**
 * A Java interface as its class file tells it, loaded or not: the names of its type variables,
 * its generic supertypes, and its instance methods, which are not synthetic, like bridges, nor private,
 * read without loading it, so that also one which cannot be loaded is told, see [readJavaInterfaceFile].
 */
internal class JavaInterfaceFile(
    val isInterface: Boolean,
    val typeParameters: List<String>,
    val supertypes: List<SignatureType>,
    val methods: List<JavaInterfaceMethod>
)

/**
 * A method of a [JavaInterfaceFile], by its [name] and JVM [descriptor], whether abstract, unlike a default one,
 * with the generic types of its parameters, or `null` if they cannot be told, like of a malformed signature.
 */
internal class JavaInterfaceMethod(
    val name: String,
    val descriptor: String,
    val isAbstract: Boolean,
    val parameterTypes: List<SignatureType>?,
    val typeParameters: List<String>
)

/**
 * A type of a generic signature of a class file: a class type of its internal name, with its type arguments,
 * a type variable, by its name, an array type, or a primitive type, by its descriptor.
 */
internal sealed interface SignatureType {

    data class Class(val name: String, val arguments: List<Argument>) : SignatureType

    data class Variable(val name: String) : SignatureType

    data class Array(val element: SignatureType) : SignatureType

    data class Base(val descriptor: Char) : SignatureType

    /**
     * A type argument, of its [variance], or a star projection, of no [type].
     */
    data class Argument(val variance: KmVariance, val type: SignatureType?)

}

/**
 * The Java interface of the class file [bytes], or the Java class, telling it is no interface, or `null` if it cannot be read.
 */
internal fun readJavaInterfaceFile(bytes: ByteArray): JavaInterfaceFile? = try {
    var isInterface = false
    var classSignature: String? = null
    var supertypeNames = emptyList<String>()
    val methods = mutableListOf<JavaInterfaceMethod>()
    classReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
        override fun visit(
            version: Int,
            access: Int,
            name: String,
            signature: String?,
            superName: String?,
            interfaces: Array<out String>?
        ) {
            isInterface = access and Opcodes.ACC_INTERFACE != 0
            classSignature = signature
            supertypeNames = interfaces?.toList().orEmpty()
        }

        override fun visitMethod(
            access: Int,
            name: String,
            descriptor: String,
            signature: String?,
            exceptions: Array<out String>?
        ): MethodVisitor? {
            val skipped = Opcodes.ACC_STATIC or Opcodes.ACC_PRIVATE or Opcodes.ACC_SYNTHETIC or Opcodes.ACC_BRIDGE
            if (access and skipped == 0 && !name.startsWith("<")) {
                val parsed = parsedSignature(signature ?: descriptor)
                methods += JavaInterfaceMethod(
                    name, descriptor, access and Opcodes.ACC_ABSTRACT != 0,
                    parsed?.parameterTypes, parsed?.typeParameters.orEmpty()
                )
            }
            return null
        }
    }, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    run {
        val parsed = classSignature?.let { parsedSignature(it) }
        JavaInterfaceFile(
            isInterface,
            parsed?.typeParameters.orEmpty(),
            parsed?.supertypes ?: supertypeNames.map { SignatureType.Class(it, emptyList()) },
            methods
        )
    }
} catch (_: Exception) {
    null
}

/**
 * This type as a Kotlin type, a class of its built-in name, like `kotlin/String` of `java/lang/String`,
 * a collection one read-only, like `kotlin/collections/List` of `java/util/List`, told by the [builtinName],
 * not nullable, of the [typeArguments] substituted for its type variables,
 * or `null` if it refers to a type variable not substituted.
 */
internal fun SignatureType.toKmType(builtinName: (String) -> String?, typeArguments: Map<String, KmType?>): KmType? = when (this) {
    is SignatureType.Variable -> typeArguments[name]
    is SignatureType.Base -> builtinName(BASE_TYPE_NAMES.getValue(descriptor))?.let { classKmType(it, emptyList()) }
    is SignatureType.Array -> when (element) {
        is SignatureType.Base -> builtinName(BASE_TYPE_NAMES.getValue(element.descriptor))
            ?.let { classKmType("${it}Array", emptyList()) }
        else -> element.toKmType(builtinName, typeArguments)?.let { classKmType("kotlin/Array", listOf(KmTypeProjection(KmVariance.INVARIANT, it))) }
    }
    is SignatureType.Class -> {
        val projections = arguments.map { argument ->
            val type = argument.type ?: return@map KmTypeProjection.STAR
            KmTypeProjection(argument.variance, type.toKmType(builtinName, typeArguments) ?: return null)
        }
        classKmType(builtinName(name.replace('/', '.')) ?: name.replace('$', '.'), projections)
    }
}

private fun classKmType(name: String, arguments: List<KmTypeProjection>): KmType = KmType().also { type ->
    type.classifier = KmClassifier.Class(name)
    type.arguments += arguments
}

private val BASE_TYPE_NAMES = mapOf(
    'Z' to "boolean", 'B' to "byte", 'C' to "char", 'S' to "short",
    'I' to "int", 'J' to "long", 'F' to "float", 'D' to "double", 'V' to "void"
)

// the parts of a class signature, or of a method signature
private class ParsedSignature(
    val typeParameters: List<String>,
    val supertypes: List<SignatureType>,
    val parameterTypes: List<SignatureType>
)

private fun parsedSignature(signature: String): ParsedSignature? = try {
    val typeParameters = mutableListOf<String>()
    val supertypes = mutableListOf<SignatureType>()
    val parameterTypes = mutableListOf<SignatureType>()
    SignatureReader(signature).accept(object : SignatureVisitor(Opcodes.ASM9) {
        override fun visitFormalTypeParameter(name: String) {
            typeParameters += name
        }
        override fun visitClassBound(): SignatureVisitor = TypeCollector {}
        override fun visitInterfaceBound(): SignatureVisitor = TypeCollector {}
        override fun visitSuperclass(): SignatureVisitor = TypeCollector {}
        override fun visitInterface(): SignatureVisitor = TypeCollector { supertypes += it }
        override fun visitParameterType(): SignatureVisitor = TypeCollector { parameterTypes += it }
        override fun visitReturnType(): SignatureVisitor = TypeCollector {}
        override fun visitExceptionType(): SignatureVisitor = TypeCollector {}
    })
    ParsedSignature(typeParameters, supertypes, parameterTypes)
} catch (_: Exception) {
    null
}

// collects one type of a signature, passing it to the collected
private class TypeCollector(private val collected: (SignatureType) -> Unit) : SignatureVisitor(Opcodes.ASM9) {

    private var className: String? = null
    private val arguments = mutableListOf<SignatureType.Argument>()

    override fun visitBaseType(descriptor: Char) = collected(SignatureType.Base(descriptor))

    override fun visitTypeVariable(name: String) = collected(SignatureType.Variable(name))

    override fun visitArrayType(): SignatureVisitor = TypeCollector { collected(SignatureType.Array(it)) }

    override fun visitClassType(name: String) {
        className = name
    }

    override fun visitInnerClassType(name: String) {
        // the type arguments of an outer class are dropped, as of no member compared here
        className = "$className$$name"
        arguments.clear()
    }

    override fun visitTypeArgument() {
        arguments += SignatureType.Argument(KmVariance.INVARIANT, null)
    }

    override fun visitTypeArgument(wildcard: Char): SignatureVisitor = TypeCollector { type ->
        val variance = when (wildcard) {
            SignatureVisitor.EXTENDS -> KmVariance.OUT
            SignatureVisitor.SUPER -> KmVariance.IN
            else -> KmVariance.INVARIANT
        }
        arguments += SignatureType.Argument(variance, type)
    }

    override fun visitEnd() = collected(SignatureType.Class(className!!, arguments.toList()))

}
