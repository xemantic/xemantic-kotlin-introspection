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

import org.objectweb.asm.AnnotationVisitor
import org.objectweb.asm.ClassReader
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes
import org.objectweb.asm.TypePath
import org.objectweb.asm.TypeReference
import org.objectweb.asm.signature.SignatureReader
import org.objectweb.asm.signature.SignatureVisitor
import org.objectweb.asm.Type as AsmType
import java.lang.reflect.Field
import java.lang.reflect.GenericArrayType
import java.lang.reflect.MalformedParameterizedTypeException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.TypeVariable
import java.lang.reflect.WildcardType
import java.lang.reflect.Array as JavaArray
import java.util.Collections
import java.util.Optional
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.jvm.functions.FunctionN
import kotlin.jvm.optionals.getOrNull
import kotlin.metadata.*
import kotlin.metadata.jvm.KotlinClassMetadata
import kotlin.metadata.jvm.annotations
import kotlin.metadata.jvm.signature
import kotlin.reflect.KCallable
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KMutableProperty
import kotlin.reflect.KParameter
import kotlin.reflect.KProperty
import kotlin.reflect.KType
import kotlin.reflect.KTypeParameter
import kotlin.reflect.KTypeProjection
import kotlin.reflect.KVariance
import kotlin.reflect.KVisibility
import kotlin.reflect.full.declaredMemberFunctions
import kotlin.reflect.full.declaredMemberProperties
import kotlin.reflect.full.isSubtypeOf
import kotlin.reflect.jvm.javaMethod
import kotlin.reflect.jvm.javaType
import kotlin.reflect.typeOf

/*
 * The declarations of the members of the built-in types described by kotlin-reflect, like the JVM-only ones,
 * which the `.kotlin_builtins` metadata does not declare, like `String.chars()`,
 * converted to the Kotlin metadata, so that they are rendered, and told to be overrides, like any other member.
 */

/**
 * Tells whether any value parameter of the [function] has no real name.
 *
 * The JVM classes of the built-in types expose, through kotlin-reflect, also their Java-only methods,
 * and the JDK is compiled without parameter names,
 * so kotlin-reflect names the parameters of these methods after their position, like `arg0`, `arg1`.
 * Such a method is still rendered with these names, as Kotlin calls it all the same,
 * while such a constructor tells a JVM constructor, like `Integer(int)`, which has no counterpart in Kotlin,
 * see [toKmBuiltinClass].
 * Only the exact positional name is matched, as real Kotlin names like `args` or `argument` are common.
 *
 * The Kotlin members of the built-in types are also backed by the same JDK methods,
 * so the presence of the parameter names in the Java reflection cannot tell them apart,
 * while their Kotlin names come from the built-in declarations,
 * and a parameterless Java-only method is told by its signature instead, see [javaOnlyFunctions].
 */
internal fun hasSyntheticParameterNames(function: KFunction<*>): Boolean =
    function.parameters.filter { it.kind == KParameter.Kind.VALUE }.withIndex().any { (position, parameter) ->
        parameter.name.let { it == null || it == "arg$position" }
    }

/**
 * Tells whether the [callable] reflected by kotlin-reflect is a JDK member of a built-in type which Kotlin does not call,
 * newer than the members mapped to the built-in type, like `String.indent(Int)`, `strip()`, or `CharSequence.getChars`,
 * which kotlin-reflect tells deprecated as "not fully supported by Kotlin compiler", mirroring the warning of K1,
 * while K2 does not resolve it at all, or one which Kotlin hides, see [HIDDEN_JDK_METHODS],
 * so that it is neither rendered, nor shadows the extensions of its signature.
 * A member whose annotations cannot be read, like one kotlin-reflect cannot describe, is not told callable either,
 * which might leave out a member Kotlin does call, rather than list one it does not.
 */
internal fun isUnsupportedByCompiler(callable: KCallable<*>): Boolean =
    reflectedValue(default = true) {
        callable.annotations.any { it is Deprecated && it.message.startsWith(UNSUPPORTED_MEMBER_MESSAGE) }
    } || callable.name in hiddenJdkMethodNames && reflectedValue(default = false) {
        (callable as? KFunction<*>)?.javaMethod?.let { jvmSignature(it) in HIDDEN_JDK_METHODS } == true
    }

/**
 * Whether the [function], a JVM-only member of a built-in type reflected by kotlin-reflect, not declared by the built-in type,
 * is one Kotlin does not call, see [isUnsupportedByCompiler], also when kotlin-reflect does not tell it,
 * as its JDK method is none of the [CONSIDERED_JDK_METHODS], declared by its class, or one of its supertypes,
 * like `describeConstable()` of `java.lang.Character`, which K2 does not resolve,
 * while kotlin-reflect 2.5 tells it of some of the built-in types as a member like any other, not deprecated as not supported,
 * like of `kotlin.Char`, `kotlin.Boolean`, or `kotlin.Enum`, as it still tells it of the other ones, like of `kotlin.Int`.
 */
internal fun isUnsupportedJvmOnlyFunction(function: KFunction<*>): Boolean =
    isUnsupportedByCompiler(function) || reflectedValue(default = false) {
        function.javaMethod?.let { isNotConsideredJdkMethod(it) } == true
    }

// whether the method of the JVM class of a built-in type is none of the CONSIDERED_JDK_METHODS, see isUnsupportedJvmOnlyFunction
private fun isNotConsideredJdkMethod(method: Method): Boolean {
    val declaringClass = method.declaringClass
    if (!declaringClass.isJdkClass || declaringClass.kotlin.qualifiedName == declaringClass.canonicalName) return false
    val nameAndDescriptor = method.name + AsmType.getMethodDescriptor(method)
    val visited = HashSet<Class<*>>()
    val pending = ArrayDeque(listOf<Class<*>>(declaringClass))
    while (pending.isNotEmpty()) {
        val clazz = pending.removeFirst()
        if (!visited.add(clazz)) continue
        if (AsmType.getInternalName(clazz) + "." + nameAndDescriptor in CONSIDERED_JDK_METHODS) return false
        clazz.superclass?.let { pending += it }
        pending += clazz.interfaces
    }
    return true
}

/**
 * The JDK methods of the JVM classes of the built-in types which the compiler considers, by their JVM signatures,
 * like `java/lang/CharSequence.chars()Ljava/util/stream/IntStream;`, see [isNotConsideredJdkMethod]:
 * the `VISIBLE_METHOD_SIGNATURES`, `HIDDEN_METHOD_SIGNATURES`, `DEPRECATED_LIST_METHODS`, and `DROP_LIST_METHOD_SIGNATURES`
 * of `JvmBuiltInsSignatures` of the compiler, compared with the copy of kotlin-reflect by `ReflectedDeclarationsTest`.
 */
internal val CONSIDERED_JDK_METHODS: Set<String> = setOf(
    "java/lang/annotation/Annotation.annotationType()Ljava/lang/Class;",
    "java/lang/Boolean.booleanValue()Z",
    "java/lang/Character.charValue()C",
    "java/lang/CharSequence.chars()Ljava/util/stream/IntStream;",
    "java/lang/CharSequence.codePoints()Ljava/util/stream/IntStream;",
    "java/lang/CharSequence.isEmpty()Z",
    "java/lang/Double.isInfinite()Z",
    "java/lang/Double.isNaN()Z",
    "java/lang/Enum.finalize()V",
    "java/lang/Enum.getDeclaringClass()Ljava/lang/Class;",
    "java/lang/Float.isInfinite()Z",
    "java/lang/Float.isNaN()Z",
    "java/lang/Iterable.forEach(Ljava/util/function/Consumer;)V",
    "java/lang/Iterable.spliterator()Ljava/util/Spliterator;",
    "java/lang/String.codePointAt(I)I",
    "java/lang/String.codePointBefore(I)I",
    "java/lang/String.codePointCount(II)I",
    "java/lang/String.compareToIgnoreCase(Ljava/lang/String;)I",
    "java/lang/String.concat(Ljava/lang/String;)Ljava/lang/String;",
    "java/lang/String.contains(Ljava/lang/CharSequence;)Z",
    "java/lang/String.contentEquals(Ljava/lang/CharSequence;)Z",
    "java/lang/String.contentEquals(Ljava/lang/StringBuffer;)Z",
    "java/lang/String.endsWith(Ljava/lang/String;)Z",
    "java/lang/String.equalsIgnoreCase(Ljava/lang/String;)Z",
    "java/lang/String.getBytes()[B",
    "java/lang/String.getBytes(II[BI)V",
    "java/lang/String.getBytes(Ljava/lang/String;)[B",
    "java/lang/String.getBytes(Ljava/nio/charset/Charset;)[B",
    "java/lang/String.getChars(II[CI)V",
    "java/lang/String.indexOf(I)I",
    "java/lang/String.indexOf(II)I",
    "java/lang/String.indexOf(Ljava/lang/String;)I",
    "java/lang/String.indexOf(Ljava/lang/String;I)I",
    "java/lang/String.intern()Ljava/lang/String;",
    "java/lang/String.isBlank()Z",
    "java/lang/String.isEmpty()Z",
    "java/lang/String.lastIndexOf(I)I",
    "java/lang/String.lastIndexOf(II)I",
    "java/lang/String.lastIndexOf(Ljava/lang/String;)I",
    "java/lang/String.lastIndexOf(Ljava/lang/String;I)I",
    "java/lang/String.lines()Ljava/util/stream/Stream;",
    "java/lang/String.matches(Ljava/lang/String;)Z",
    "java/lang/String.offsetByCodePoints(II)I",
    "java/lang/String.regionMatches(ILjava/lang/String;II)Z",
    "java/lang/String.regionMatches(ZILjava/lang/String;II)Z",
    "java/lang/String.repeat(I)Ljava/lang/String;",
    "java/lang/String.replaceAll(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
    "java/lang/String.replace(CC)Ljava/lang/String;",
    "java/lang/String.replaceFirst(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",
    "java/lang/String.replace(Ljava/lang/CharSequence;Ljava/lang/CharSequence;)Ljava/lang/String;",
    "java/lang/String.split(Ljava/lang/String;I)[Ljava/lang/String;",
    "java/lang/String.split(Ljava/lang/String;)[Ljava/lang/String;",
    "java/lang/String.startsWith(Ljava/lang/String;I)Z",
    "java/lang/String.startsWith(Ljava/lang/String;)Z",
    "java/lang/String.substring(II)Ljava/lang/String;",
    "java/lang/String.substring(I)Ljava/lang/String;",
    "java/lang/String.toCharArray()[C",
    "java/lang/String.toLowerCase()Ljava/lang/String;",
    "java/lang/String.toLowerCase(Ljava/util/Locale;)Ljava/lang/String;",
    "java/lang/String.toUpperCase()Ljava/lang/String;",
    "java/lang/String.toUpperCase(Ljava/util/Locale;)Ljava/lang/String;",
    "java/lang/String.trim()Ljava/lang/String;",
    "java/lang/Throwable.addSuppressed(Ljava/lang/Throwable;)V",
    "java/lang/Throwable.fillInStackTrace()Ljava/lang/Throwable;",
    "java/lang/Throwable.getLocalizedMessage()Ljava/lang/String;",
    "java/lang/Throwable.getStackTrace()[Ljava/lang/StackTraceElement;",
    "java/lang/Throwable.getSuppressed()[Ljava/lang/Throwable;",
    "java/lang/Throwable.initCause(Ljava/lang/Throwable;)Ljava/lang/Throwable;",
    "java/lang/Throwable.printStackTrace(Ljava/io/PrintStream;)V",
    "java/lang/Throwable.printStackTrace(Ljava/io/PrintWriter;)V",
    "java/lang/Throwable.printStackTrace()V",
    "java/lang/Throwable.setStackTrace([Ljava/lang/StackTraceElement;)V",
    "java/util/Collection.parallelStream()Ljava/util/stream/Stream;",
    "java/util/Collection.removeIf(Ljava/util/function/Predicate;)Z",
    "java/util/Collection.spliterator()Ljava/util/Spliterator;",
    "java/util/Collection.stream()Ljava/util/stream/Stream;",
    "java/util/Collection.toArray()[Ljava/lang/Object;",
    "java/util/Collection.toArray([Ljava/lang/Object;)[Ljava/lang/Object;",
    "java/util/Iterator.forEachRemaining(Ljava/util/function/Consumer;)V",
    "java/util/List.addFirst(Ljava/lang/Object;)V",
    "java/util/List.addLast(Ljava/lang/Object;)V",
    "java/util/List.getFirst()Ljava/lang/Object;",
    "java/util/List.getLast()Ljava/lang/Object;",
    "java/util/List.removeFirst()Ljava/lang/Object;",
    "java/util/List.removeLast()Ljava/lang/Object;",
    "java/util/List.replaceAll(Ljava/util/function/UnaryOperator;)V",
    "java/util/List.reversed()Ljava/util/List;",
    "java/util/List.sort(Ljava/util/Comparator;)V",
    "java/util/Map.computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;",
    "java/util/Map.computeIfPresent(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;",
    "java/util/Map.compute(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;",
    "java/util/Map.forEach(Ljava/util/function/BiConsumer;)V",
    "java/util/Map.getOrDefault(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/Map.merge(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;",
    "java/util/Map.putIfAbsent(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/Map.replaceAll(Ljava/util/function/BiFunction;)V",
    "java/util/Map.replace(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/Map.replace(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Z"
)

private const val UNSUPPORTED_MEMBER_MESSAGE = "This member is not fully supported by Kotlin compiler"

/**
 * The JDK methods of the built-in types which Kotlin hides, though kotlin-reflect lists them without telling,
 * like `getDeclaringClass()` of `java.lang.Enum`, in favor of the `declaringJavaClass` extension,
 * or `reversed()` of `java.util.List` since JDK 21, so that `list.reversed()` calls the `Iterable<T>.reversed()` extension,
 * or `isEmpty()` of `java.lang.CharSequence` since JDK 15, in favor of the `CharSequence.isEmpty()` extension,
 * by their JVM signatures, see [jvmSignature]: the `HIDDEN_METHOD_SIGNATURES` of `JvmBuiltInsSignatures` of the compiler,
 * but the ones of the final classes, like `String.intern()`, which kotlin-reflect leaves out itself,
 * compared with the copy of kotlin-reflect by `ReflectedDeclarationsTest`.
 */
internal val HIDDEN_JDK_METHODS: Set<String> = setOf(
    "java/lang/CharSequence.isEmpty()Z",
    "java/lang/Enum.finalize()V",
    "java/lang/Enum.getDeclaringClass()Ljava/lang/Class;",
    "java/util/List.reversed()Ljava/util/List;",
    "java/util/List.sort(Ljava/util/Comparator;)V"
)

// telling most members apart without resolving their JVM methods
private val hiddenJdkMethodNames: Set<String> = HIDDEN_JDK_METHODS.mapTo(HashSet()) { it.substringAfter('.').substringBefore('(') }

/**
 * Whether the [method], of a Java class, overrides one of the [HIDDEN_JDK_METHODS] of its supertypes,
 * like the `reversed()` of `java.util.LinkedList`, of `java.util.List`, which Kotlin hides in the subclasses too,
 * so that `linkedList.reversed()` calls the `Iterable<T>.reversed()` extension.
 */
internal fun overridesHiddenJdkMethod(method: Method): Boolean =
    method.name in hiddenJdkMethodNames && reflectedValue(default = false) {
        val parameterTypes = method.parameterTypes
        val visited = HashSet<Class<*>>()
        val pending = ArrayDeque<Class<*>>()
        fun Class<*>.enqueueSupertypes() {
            superclass?.let { pending += it }
            pending += interfaces
        }
        method.declaringClass.enqueueSupertypes()
        while (pending.isNotEmpty()) {
            val type = pending.removeFirst()
            if (!visited.add(type)) continue
            // also among the bridges, like the reversed(): SequencedCollection of java.util.List
            val overridden = type.declaredMethods.filter { it.name == method.name && it.parameterTypes.contentEquals(parameterTypes) }
            if (overridden.any { jvmSignature(it) in HIDDEN_JDK_METHODS }) return@reflectedValue true
            type.enqueueSupertypes()
        }
        false
    }

/**
 * Whether the Java [method] overrides a method of a supertype of its class which kotlin-reflect describes as a built-in type,
 * like the `contains(Object)` of `java.util.Collection`, described as `Collection`, or the `hashCode()` of `java.lang.Object`,
 * by the same name and parameter types, or of the erasures of the type arguments given for its type variables,
 * see [toKmJavaFunction], like `compareTo(File)` of `java.io.File` the `compareTo(T)` of `java.lang.Comparable<File>`,
 * erased to `Object`, unlike an overload, like `equals(File)`, or `clone()`, a member of `java.lang.Object` but not of `kotlin.Any`,
 * or `toArray`, which Kotlin hides of the collection types, like `Set`, but not of a Java class, so that the override is the member.
 */
internal fun overridesBuiltinJavaMethod(method: Method): Boolean {
    val parameterTypes = method.parameterTypes
    val visited = HashSet<Class<*>>()
    val pending = ArrayDeque<Class<*>>()
    fun Class<*>.enqueueSupertypes() {
        superclass?.let { pending += it }
        pending += interfaces
    }
    method.declaringClass.enqueueSupertypes()
    // an interface, like java.util.Collection, also overrides the methods of java.lang.Object
    if (method.declaringClass.isInterface) pending += Any::class.java
    while (pending.isNotEmpty()) {
        val type = pending.removeFirst()
        if (!visited.add(type)) continue
        if (type.kotlin.qualifiedName != type.canonicalName &&
            type.declaredMethods.any { overridden ->
                overridden.name == method.name && overridden.parameterCount == parameterTypes.size &&
                    (overridden.name != "toArray" || !Collection::class.java.isAssignableFrom(type)) &&
                    (type != Any::class.java || overridden.name in ANY_MEMBER_NAMES) &&
                    overridden.genericParameterTypes.indices.all { index ->
                        val erased = overridden.parameterTypes[index]
                        erased == parameterTypes[index] ||
                            (overridden.genericParameterTypes[index] is TypeVariable<*> && erased.isAssignableFrom(parameterTypes[index]))
                    }
            }
        ) {
            return true
        }
        type.enqueueSupertypes()
    }
    return false
}

// the methods of java.lang.Object which kotlin.Any declares, see overridesBuiltinJavaMethod
private val ANY_MEMBER_NAMES = setOf("equals", "hashCode", "toString")

/**
 * The method of the [methods] of a class of the [name] and the parameter types of the JVM method [descriptor],
 * the JVM method of a member, or an override of it of a covariant return type: the one of the [descriptor] exactly,
 * or else one which is not a bridge, as the JVM reflects the methods of a class in no particular order,
 * which differs with what was loaded before, like the bridge `getP()Object` next to the abstract `getP()String`
 * of a property declared abstract again given String, or `null` if there is none.
 */
internal fun methodOfParameters(methods: List<Method>, name: String, descriptor: String): Method? {
    val parameters = descriptor.substringBefore(')')
    val candidates = methods.filter { it.name == name && AsmType.getMethodDescriptor(it).substringBefore(')') == parameters }
    return candidates.firstOrNull { AsmType.getMethodDescriptor(it) == descriptor }
        ?: candidates.firstOrNull { !it.isBridge }
        ?: candidates.firstOrNull()
}

/**
 * The JVM signature of the [method], like `java/util/List.reversed()Ljava/util/List;`, see [HIDDEN_JDK_METHODS].
 */
internal fun jvmSignature(method: Method): String =
    AsmType.getInternalName(method.declaringClass) + "." + method.name + AsmType.getMethodDescriptor(method)

/**
 * A [value] which kotlin-reflect builds from the metadata of the built-ins, like an annotation,
 * or the companion object of a built-in type,
 * or the [default] when it cannot be read, like a parameter with the default value, absent from the metadata,
 * whose getter throws `KotlinReflectionInternalError`, as for the `level` of `@Deprecated` of `Long.toChar()`,
 * but never when the virtual machine fails, like when out of memory.
 */
internal inline fun <T> reflectedValue(default: T, value: () -> T): T = try {
    value()
} catch (_: Exception) {
    default
} catch (e: Error) {
    if (e is VirtualMachineError) throw e
    default
}

/**
 * The ids of the type parameters a reflected declaration can refer to, by their names:
 * the ones of its declaring class, declared in the Kotlin metadata, see [classTypeParameters],
 * and its own ones, numbered after them, see [withOwn].
 */
internal class ReflectedTypeParameters(private val ids: Map<String, Int>) {

    /**
     * The id of a type parameter, or `-1` if it is not in scope, rendered then with a placeholder name.
     */
    fun idOf(typeParameter: KTypeParameter): Int = idOf(typeParameter.name)

    /**
     * The id of a type parameter named [name], like for a type variable of Java, see [toKmJavaType].
     */
    fun idOf(name: String): Int = ids[name] ?: -1

    /**
     * The type parameters in scope of a declaration declaring the [own] type parameters,
     * shadowing the ones of the class of the same name.
     */
    fun withOwn(own: List<KTypeParameter>): ReflectedTypeParameters = withOwnNamed(own.map { it.name })

    /**
     * The type parameters in scope of a declaration declaring its own ones, by their [names], see [withOwn].
     */
    fun withOwnNamed(names: List<String>): ReflectedTypeParameters {
        val firstId = (ids.values.maxOrNull() ?: -1) + 1
        return ReflectedTypeParameters(ids + names.mapIndexed { index, name -> name to firstId + index })
    }

    companion object {

        /**
         * The type parameters of a class, by their names, with the ids of the Kotlin metadata, see [KmTypeParameter.id].
         */
        fun classTypeParameters(typeParameters: List<KmTypeParameter>): ReflectedTypeParameters =
            ReflectedTypeParameters(typeParameters.associate { it.name to it.id })

        /**
         * The type parameters of a Java class, see [classTypeParameters], after the ones of its outer classes,
         * if it is an inner class, named [outerNames], see [outerTypeParameterNames], numbered from 0, from the outermost one,
         * as for the outer classes themselves, shadowed by the ones of the class of the same names.
         */
        fun javaClassTypeParameters(outerNames: List<String>, typeParameters: List<KmTypeParameter>): ReflectedTypeParameters =
            ReflectedTypeParameters(
                outerNames.withIndex().associate { (id, name) -> name to id } + typeParameters.associate { it.name to it.id }
            )

    }

}

/**
 * The names of the type parameters of the outer classes of this Java class, if it is an inner class,
 * like `T` of `Outer<T>.Inner`, the outermost first, which its members might refer to, see [toKmJavaClassHeader].
 */
internal fun Class<*>.outerTypeParameterNames(): List<String> = reflectedValue(default = emptyList()) {
    // a member class of an interface is static, so is a nested enum, record or interface
    val outer = declaringClass?.takeUnless { Modifier.isStatic(modifiers) || isInterface } ?: return@reflectedValue emptyList()
    outer.outerTypeParameterNames() + outer.typeParameters.map { it.name }
}

/**
 * Whether this Java class is an inner class, a member class which is not static, see [outerTypeParameterNames].
 */
private fun Class<*>.isInnerClass(): Boolean =
    reflectedValue(default = false) { declaringClass != null && !Modifier.isStatic(modifiers) && !isInterface }

/**
 * The declaration of this built-in type in the Kotlin metadata, named like `kotlin/String`, as kotlin-reflect describes it,
 * when its declaration in the `.kotlin_builtins` resources cannot be read, see [readKotlinBuiltinClasses].
 *
 * kotlin-reflect describes the JVM class, like `java.lang.String`, so that the declaration is approximate:
 * its supertypes are only the Kotlin ones, its members are the ones the JVM class declares,
 * but the Java-only ones, see [javaOnlyFunctions], like `initCause(arg0: Throwable?)`, or `fillInStackTrace()`,
 * left to the JVM-only members, like when the declarations of the built-ins are read,
 * so that they are hidden by extensions, and overridden, alike,
 * and the ones Kotlin does not call, see [isUnsupportedByCompiler],
 * and its constructors are the ones of the JVM class whose parameter names are known, like `String()`,
 * see [hasSyntheticParameterNames],
 * as the others, like `Integer(int)`, have no counterpart in Kotlin.
 * Its companion object is not declared.
 */
internal fun KClass<*>.toKmBuiltinClass(name: String): KmClass {
    val kmClass = toKmClassHeader(name) { typeParameters ->
        supertypes
            .filter { supertype -> (supertype.classifier as? KClass<*>)?.qualifiedName?.startsWith("kotlin.") == true }
            .map { it.toKmType(typeParameters) }
    }
    val typeParameters = ReflectedTypeParameters.classTypeParameters(kmClass.typeParameters)
    val functions = declaredMemberFunctions.filter { '$' !in it.name && !isUnsupportedByCompiler(it) }
    val javaOnly = javaOnlyFunctions(functions)
    functions
        .filter { it !in javaOnly }
        .mapTo(kmClass.functions) { function ->
            function.toKmFunction(typeParameters).also { it.modality = it.modality.finalIn(kmClass) }
        }
    declaredMemberProperties
        .filter { '$' !in it.name && !isUnsupportedByCompiler(it) }
        .mapTo(kmClass.properties) { property ->
            property.toKmProperty(typeParameters).also { it.modality = it.modality.finalIn(kmClass) }
        }
    constructors
        .filter { it.visibility == KVisibility.PUBLIC && !hasSyntheticParameterNames(it) }
        .mapTo(kmClass.constructors) { constructor ->
            KmConstructor().also { kmConstructor ->
                kmConstructor.visibility = Visibility.PUBLIC
                // a constructor infers the type arguments of the class at the call, like a function its own ones,
                // which are never taken as not nullable, so that isNotNullClassTypeParameter is never asked for
                constructor.parameters.withIndex().mapTo(kmConstructor.valueParameters) { (position, parameter) ->
                    parameter.toKmValueParameter(
                        position, typeParameters, ownTypeParameters = this.typeParameters, isNotNullClassTypeParameter = lazyOf(true),
                        givenTypeVariables = lazyOf(emptySet())
                    )
                }
            }
        }
    return kmClass
}

/**
 * The Java-only ones of the [functions] of a built-in type described by kotlin-reflect, see [toKmBuiltinClass],
 * which it does not tell apart from the ones the built-in type declares, both backed by the JDK methods:
 * the ones whose parameter names are not known, like `initCause(arg0: Throwable?)`, see [hasSyntheticParameterNames],
 * the ones referring to a platform type, like `fillInStackTrace(): Throwable!`, or to a Java class,
 * like `stream(): java.util.stream.Stream<E>` of `Collection`, which no built-in declaration does,
 * and the overloads of these, like `printStackTrace()`, as a built-in type never overloads a JDK method it does not map,
 * which `ReflectedDeclarationsTest` guards, comparing the members left with the ones of the `.kotlin_builtins` declarations.
 */
private fun javaOnlyFunctions(functions: List<KFunction<*>>): Set<KFunction<*>> {
    val javaOnly = functions.filterTo(HashSet()) { function ->
        // a function whose types cannot be read is no built-in member, which always has readable types
        hasSyntheticParameterNames(function) || reflectedValue(default = true) {
            (function.parameters.filter { it.kind == KParameter.Kind.VALUE }.map { it.type } + function.returnType)
                .any { it.refersToJavaType() }
        }
    }
    val javaOnlyNames = javaOnly.mapTo(HashSet()) { it.name }
    return functions.filterTo(javaOnly) { it.name in javaOnlyNames }
}

/**
 * Whether this type, or one of its type arguments, is a platform type, see [isPlatformNullable], or a Java class,
 * one not of the `kotlin.*` packages, see [javaOnlyFunctions].
 */
private fun KType.refersToJavaType(): Boolean =
    isPlatformNullable ||
        (classifier as? KClass<*>)?.qualifiedName?.startsWith("kotlin.") == false ||
        arguments.any { it.type?.refersToJavaType() == true }

/**
 * The declaration of this Java class in the Kotlin metadata, named like `java/util/ArrayList`, as kotlin-reflect describes it,
 * without its members, which the caller describes one by one, see [toKmFunction], and [toKmProperty].
 * Its supertypes are named by their JVM classes, see [supertypeName],
 * like `kotlin/collections/MutableList` of `java.util.List`, as kotlin-reflect tells only its read-only counterpart,
 * and the wildcards bounded by `Object` in their type arguments, at the positions given by [objectWildcards],
 * are `out Any`, like `? extends Object`, which kotlin-reflect tells as a star projection, like the wildcard `?`.
 * The type arguments of its raw Kotlin supertypes are erased as their declarations tell, given by [kmClassOf],
 * see [eraseRawKotlinArguments], read from the Kotlin metadata of their classes by default, or else the ones already read.
 */
internal fun KClass<*>.toKmJavaClassHeader(
    name: String,
    objectWildcards: (supertype: Class<*>) -> Set<List<Int>> = { emptySet() },
    kmClassOf: (Class<*>) -> KmClass? = ::readKmClass,
    supertypeName: (Class<*>) -> String
): KmClass =
    toKmClassHeader(name, outerTypeParameterNames = java.outerTypeParameterNames(), isInner = java.isInnerClass()) { typeParameters ->
        val genericSupertypes = (listOfNotNull(java.genericSuperclass) + java.genericInterfaces)
            .filterIsInstance<ParameterizedType>()
            .associateBy { it.rawType }
        supertypes.map { supertype ->
            supertype.toKmType(typeParameters).also { type ->
                (supertype.classifier as? KClass<*>)?.let { supertypeClass ->
                    type.classifier = KmClassifier.Class(supertypeName(supertypeClass.java))
                    objectWildcards(supertypeClass.java).forEach { path -> type.projectObjectWildcard(path) }
                    val genericSupertype = genericSupertypes[supertypeClass.java]
                    if (genericSupertype != null) {
                        type.markRawTypeArguments(genericSupertype)
                        // the platform types of its type arguments, rendered in the value parameters of the members as the
                        // widest types kotlinc accepts, see widenedParameterType, but of a JDK class, or one marked by @NullMarked
                        if (!java.isJdkClass && reflectedValue(default = true) { nullMarking(java) } != true) {
                            genericSupertype.actualTypeArguments.forEachIndexed { index, argument ->
                                type.arguments.getOrNull(index)?.type?.markJavaPlatformTypes(argument, isNested = true) { false }
                            }
                        }
                    } else {
                        type.eraseRawKotlinArguments(kmClassOf(supertypeClass.java))
                    }
                    reflectedValue(default = Unit) { type.enhanceSupertypeArguments(java, supertypeClass.java) }
                }
            }
        }
    }

/**
 * The supertypes of this Java class, as its generic signature tells them, named by their JVM classes, see [supertypeName],
 * their type arguments the type parameters of the class, by their indices, like the ones of [toKmJavaClassHeader],
 * like `java.util.SequencedCollection<E>` of `java.util.List<E>`, or `java.util.Collection<E>` before JDK 21,
 * the ones Kotlin sees of a JDK class named as a supertype, like `abstract class X : java.util.List<String>`,
 * which kotlin-reflect describes as a built-in type, like `List`, of the supertypes of that one,
 * or `null` when they take other type arguments than its type parameters.
 */
internal fun Class<*>.javaSignatureSupertypes(supertypeName: (Class<*>) -> String): List<KmType>? {
    val ids = typeParameters.withIndex().associate { (index, typeVariable) -> typeVariable as Type to index }
    return (listOfNotNull(genericSuperclass) + genericInterfaces).map { supertype ->
        when (supertype) {
            is Class<*> -> classType(supertypeName(supertype)).takeIf { supertype.typeParameters.isEmpty() } ?: return null
            is ParameterizedType -> {
                val rawType = supertype.rawType as? Class<*> ?: return null
                classType(supertypeName(rawType)).also { type ->
                    supertype.actualTypeArguments.mapTo(type.arguments) { argument ->
                        val id = ids[argument] ?: return null
                        KmTypeProjection(KmVariance.INVARIANT, KmType().also { it.classifier = KmClassifier.TypeParameter(id) })
                    }
                }
            }
            else -> return null
        }
    }
}

/**
 * The declaration of the Kotlin [clazz], read from its Kotlin metadata, or `null` if it has none, like a Java class,
 * or if it cannot be read, see [toKmJavaClassHeader].
 */
internal fun readKmClass(clazz: Class<*>): KmClass? =
    clazz.getAnnotation(Metadata::class.java)?.let { (parseKotlinMetadata(it) as? KotlinClassMetadata.Class)?.kmClass }

/**
 * The Kotlin metadata of the [metadata] annotation, or `null` if it cannot be read.
 *
 * The members of a `companion { }` block of a class, since Kotlin 2.5, like `of(vararg elements: T)` of `Sequence`,
 * are left out: they are JVM statics, called only on the class name, like `Sequence.of(1, 2)`,
 * and only with the experimental `-Xcompanion-blocks`, while the metadata lists them with the members of the instances.
 */
@OptIn(ExperimentalCompanionBlocks::class)
internal fun parseKotlinMetadata(metadata: Metadata): KotlinClassMetadata? = try {
    KotlinClassMetadata.readLenient(metadata).also { classMetadata ->
        if (classMetadata is KotlinClassMetadata.Class) {
            classMetadata.kmClass.functions.removeAll { it.isCompanionBlockMember }
            classMetadata.kmClass.properties.removeAll { it.isCompanionBlockMember }
        }
    }
} catch (_: IllegalArgumentException) {
    null
}

/**
 * Marks the type arguments of this supertype of the Java class [type], of the class [supertype], also the nested ones,
 * nullable, or not, as annotated, see [JavaClassNullability.supertypeArguments], like `Base<String?>` of `Base<@Nullable String>`,
 * a type variable not nullable definitely, like `Base<V & Any>` of `Base<@NotNull V>`, a class marked, see [JAVA_NOT_NULL_MARKER],
 * which the compiler substitutes for the type parameters of the supertype in the members inherited from it,
 * while the ones not annotated are told by the class giving them, see [givesPlatformTypeArguments].
 */
private fun KmType.enhanceSupertypeArguments(type: Class<*>, supertype: Class<*>) {
    if (type.isJdkClass || arguments.isEmpty()) return
    // by the indices of the supertypes in the class file, the superclass at -1, see TypeReference.getSuperTypeIndex
    val index = if (type.superclass == supertype) -1 else type.interfaces.indexOf(supertype).takeIf { it >= 0 } ?: return
    javaNullabilities.get(type).supertypeArguments[index]?.forEach { (path, isNullable) ->
        nestedType(path)?.let { nested ->
            nested.markNullable(isNullable, isDefinitelyNonNull = !isNullable)
            nested.unmarkPlatformType()
            if (!isNullable && nested.classifier is KmClassifier.Class) nested.annotations += KmAnnotation(JAVA_NOT_NULL_MARKER, emptyMap())
        }
    }
}

/**
 * Whether the generic signature of the class [type], the bounds of its type parameters, and its generic supertypes,
 * refers only to classes which can be loaded, also to the ones relocated with it, like by shading, by their rewritten names,
 * unlike to a class missing from the classpath, also one nested in a type argument, like the `Absent` of `W : List<Absent>`,
 * which the JDK reifies only when asked for, see #386.
 */
internal fun resolvesGenericSignature(type: Class<*>): Boolean = resolvesTypes {
    // read inside the try of resolvesTypes, as a supertype naming a missing class throws already here,
    // like the Comparable<Absent> of interface M01<V> : Map<V, V>, Comparable<Absent>, see #386
    type.typeParameters.asList() + listOfNotNull(type.genericSuperclass) + type.genericInterfaces
}

// whether the reified types, and the types they refer to, all the way down, refer only to classes which can be loaded,
// each type variable walked through its bounds once
private fun resolvesTypes(types: () -> List<Type>): Boolean = try {
    val visited = HashSet<TypeVariable<*>>()
    fun Type.walk() {
        when (this) {
            is ParameterizedType -> {
                rawType
                actualTypeArguments.forEach { it.walk() }
                ownerType?.walk()
            }
            is GenericArrayType -> genericComponentType.walk()
            is WildcardType -> (upperBounds + lowerBounds).forEach { it.walk() }
            is TypeVariable<*> -> if (visited.add(this)) bounds.forEach { it.walk() }
        }
    }
    types().forEach { it.walk() }
    true
} catch (_: LinkageError) {
    false
} catch (_: TypeNotPresentException) {
    false
} catch (_: MalformedParameterizedTypeException) {
    false
}

/**
 * Whether the class [type], or a class its supertypes reach, also through their type arguments, and the supertypes of these,
 * like `NullableList` of `interface Holder<V> : Producer<NullableList<V>>` of `List<Holder<V>>`,
 * is a Java class annotating a type argument of its supertype as nullable, or not,
 * see [JavaClassNullability.supertypeArguments], like `interface NullableList<V> extends List<@Nullable V>`,
 * whose supertypes told by its generic signature alone are not the ones the compiler sees,
 * also when the supertypes of a class cannot be told, like of one referring to a missing class.
 */
internal fun annotatesJavaSupertypeArguments(type: Class<*>, visited: MutableSet<Class<*>> = HashSet()): Boolean {
    if (type.isJdkClass || !visited.add(type)) return false
    if (type.getAnnotation(Metadata::class.java) == null && javaNullabilities.get(type).supertypeArguments.isNotEmpty()) return true
    // the classes a type refers to, like List, and Holder, of List<Holder<V>>
    fun Type.classes(): List<Class<*>> = when (this) {
        is Class<*> -> listOf(if (isArray) componentType else this)
        is ParameterizedType -> listOfNotNull(rawType as? Class<*>) + actualTypeArguments.flatMap { it.classes() } +
            ownerType?.classes().orEmpty()
        is GenericArrayType -> genericComponentType.classes()
        is WildcardType -> (upperBounds + lowerBounds).flatMap { it.classes() }
        else -> emptyList()
    }
    val reached = try {
        (listOfNotNull(type.genericSuperclass) + type.genericInterfaces).flatMap { it.classes() }
    } catch (_: LinkageError) {
        return true
    } catch (_: TypeNotPresentException) {
        return true
    } catch (_: MalformedParameterizedTypeException) {
        return true
    }
    return reached.any { annotatesJavaSupertypeArguments(it, visited) }
}

/**
 * Whether the Java class [type] gives the type arguments of its direct supertype, the class [supertype], as platform types,
 * like the `String!` of `Base<String>`, also its own type parameters, like the `X!` of `Base<X>`,
 * which the members inherited from the supertype take in place of its type parameters, accepting `null`,
 * unless the compiler reads them as given, not nullable, also a type parameter, of the type argument given for it in turn:
 * the ones of a supertype given none, the ones given by a class marked by `@NullMarked`, see [nullMarking],
 * and the ones given for the type parameters of a supertype marked by it, of bounds which are not nullable,
 * see [JavaClassNullability.nullableBounds], like the `T` of a marked `Base<T>`, whose `take(T)` takes `String`
 * for a class not marked extending `Base<String>`: all of them, or the one of the type parameter at the [index], when given,
 * which is neither a platform type when annotated.
 */
internal fun givesPlatformTypeArguments(type: Class<*>, supertype: Class<*>, index: Int? = null): Boolean = reflectedValue(default = true) {
    if (supertype.typeParameters.isEmpty() && (supertype.enclosingClass == null || Modifier.isStatic(supertype.modifiers))) {
        return@reflectedValue false
    }
    if (type.isJdkClass) return@reflectedValue true
    if (nullMarking(type) == true) return@reflectedValue false
    // or the one annotated, like the `@NonNull String` of `Base<String, @NonNull String>`, see enhanceSupertypeArguments
    if (index != null) {
        val supertypeIndex = if (type.superclass == supertype) -1 else type.interfaces.indexOf(supertype)
        if ("$index;" in javaNullabilities.get(type).supertypeArguments[supertypeIndex].orEmpty()) return@reflectedValue false
    }
    supertype.isJdkClass || supertype.isKotlinClass || nullMarking(supertype) != true ||
        javaNullabilities.get(supertype).nullableBounds.let { if (index == null) it.isNotEmpty() else index in it }
}

/**
 * Whether the type parameter at the [index] of the Java class [declaring] is given a platform type by the class giving it
 * on the way from the [inheriting] class, the first one reached, the superclasses before the interfaces:
 * a Java class giving it so, see [givesPlatformTypeArguments], like the `String!` of an `extends MBox<String>` not marked,
 * for the `T` of a `T extends @Nullable Object` of a marked `MBox`, or a class passing it a type variable of its own,
 * given a platform type in turn, also a Kotlin class, like `KBox<U> : MBox<U>()`, whose type arguments are as declared otherwise.
 */
internal fun isGivenPlatformTypeArgument(inheriting: Class<*>, declaring: Class<*>, index: Int): Boolean = reflectedValue(default = false) {
    if (index < 0 || inheriting == declaring) return@reflectedValue false
    val pending = ArrayDeque(listOf(inheriting))
    val visited = HashSet<Class<*>>()
    while (pending.isNotEmpty()) {
        val giver = pending.removeFirst()
        if (!visited.add(giver)) continue
        for (supertype in listOfNotNull(giver.genericSuperclass) + giver.genericInterfaces) {
            val raw = ((supertype as? ParameterizedType)?.rawType ?: supertype) as? Class<*> ?: continue
            if (raw != declaring) {
                if (declaring.isAssignableFrom(raw)) pending += raw
                continue
            }
            // a Kotlin class gives its type arguments as declared, but passes its own type parameter on
            if (!giver.isKotlinClass && givesPlatformTypeArguments(giver, declaring, index)) return@reflectedValue true
            val argument = (supertype as? ParameterizedType)?.actualTypeArguments?.getOrNull(index) as? TypeVariable<*>
                ?: return@reflectedValue false
            return@reflectedValue isGivenPlatformTypeArgument(inheriting, giver, giver.typeParameters.indexOf(argument))
        }
    }
    false
}

/**
 * The methods of the Java [type] by the order of their declarations, each by its name and its JVM descriptor,
 * as its class file tells them, unlike the reflection, or none, if it cannot be read.
 */
internal fun javaMethodOrder(type: Class<*>): Map<String, Int> = javaNullabilities.get(type).methodOrder

/**
 * Whether the Java class [type] annotates the nullability of the elements of the array it gives as the type argument at the [index]
 * of its direct supertype named [supertypeName], by its Kotlin name, like `p/Outer.Nested` of the `p.Outer$Nested` of the JVM,
 * see [kotlinClassName], like `JavaAcceptor<@NotNull String[]>`, unlike a `String[]`, of platform elements,
 * see [JavaClassNullability.supertypeArguments].
 */
internal fun annotatesGivenArrayElements(type: Class<*>, supertypeName: String, index: Int): Boolean = reflectedValue(default = false) {
    if (type.isKotlinClass || type.isJdkClass) return@reflectedValue false
    val supertypeIndex = if (type.superclass?.let(::kotlinClassName) == supertypeName) -1 else {
        type.interfaces.indexOfFirst { kotlinClassName(it) == supertypeName }.takeIf { it >= 0 } ?: return@reflectedValue false
    }
    javaNullabilities.get(type).supertypeArguments[supertypeIndex]?.containsKey("$index;[") == true
}

/**
 * Whether the Java class [type] gives the type argument of the type parameter at the [index] of its direct supertype,
 * the class [supertype], annotated nullable, like the `@Nullable Integer` of `Base<@Nullable Integer>`, no platform type,
 * see [givesPlatformTypeArguments], yet accepting `null` like one, unlike the one annotated not null.
 */
internal fun givesNullableTypeArgument(type: Class<*>, supertype: Class<*>, index: Int): Boolean = reflectedValue(default = false) {
    // not the ones of the superclass, at -1, for a class which is no direct supertype
    val supertypeIndex = if (type.superclass == supertype) -1 else type.interfaces.indexOf(supertype).takeIf { it >= 0 }
    supertypeIndex != null && !type.isKotlinClass && !type.isJdkClass &&
        javaNullabilities.get(type).supertypeArguments[supertypeIndex]?.get("$index;") == true
}

/**
 * Whether the Java class [type] gives the type argument at the [index] of its superclass as a platform type, as written,
 * like the `Integer` of `extends D<Integer>`, or the `W` of `extends D<W>`, unlike one annotated, also where nested,
 * like `D<@NotNull Integer>`, or `D<@Nullable W>`, or one of a class marked by `@NullMarked`, also by its package (#433).
 */
internal fun givesPlainSuperclassTypeArgument(type: Class<*>, index: Int): Boolean = reflectedValue(default = false) {
    !type.isKotlinClass && !type.isJdkClass && nullMarking(type) != true &&
        javaNullabilities.get(type).supertypeArguments[-1].orEmpty().keys.none { it.startsWith("$index;") }
}

/**
 * Whether the Java class [type] gives the type argument at the [index] of its superclass as a platform type at the top,
 * like the `List<@NotNull Integer>` of `extends D<List<@NotNull Integer>>`, the `(List<Int>)!`,
 * unlike an `@NotNull Integer`, or one of a class marked by `@NullMarked`, also by its package (#450).
 */
internal fun givesPlainTopSuperclassTypeArgument(type: Class<*>, index: Int): Boolean = reflectedValue(default = false) {
    !type.isKotlinClass && !type.isJdkClass && nullMarking(type) != true &&
        "$index;" !in javaNullabilities.get(type).supertypeArguments[-1].orEmpty()
}

/**
 * Whether the Java class [type], marked by `@NullMarked`, also by its package, gives a type variable of its own,
 * of a nullable bound, see [JavaClassNullability.nullableBounds], not annotated, as the type argument at the [index] of its superclass,
 * like the `W` of `JM<W extends @Nullable Object> extends D<W>`, of the nullability of the type it is given in turn (#450).
 */
internal fun passesNullableBoundedTypeVariable(type: Class<*>, index: Int): Boolean = reflectedValue(default = false) {
    if (type.isKotlinClass || type.isJdkClass || nullMarking(type) != true) return@reflectedValue false
    val argument = (type.genericSuperclass as? ParameterizedType)?.actualTypeArguments?.getOrNull(index) as? TypeVariable<*>
        ?: return@reflectedValue false
    val nullability = javaNullabilities.get(type)
    type.typeParameters.indexOf(argument) in nullability.nullableBounds &&
        nullability.supertypeArguments[-1].orEmpty().keys.none { it.startsWith("$index;") }
}

/**
 * Erases the type arguments of this raw supertype of a Java class, when it is a Kotlin class, declared by the [supertypeClass],
 * to the bounds of its type parameters, as kotlinc erases them, see [rawErasure], like `Any?` of `T`,
 * or `CharSequence` of `T : CharSequence`, like `Box<List<Any?>>` of the raw `ListBox`, where `interface ListBox<T> : Box<List<T>>`,
 * unlike kotlin-reflect, which tells them as not nullable, made platform types then, see [JAVA_ERASURE_MARKER],
 * told by its Kotlin metadata, which tells a mutable collection apart from a read-only one, unlike kotlin-reflect,
 * or else marks them as not told exactly, see [JAVA_INEXACT_ERASURE_MARKER],
 * while the ones of a Java class, like `Any!` of the raw `java.util.List`, are platform types in kotlinc too.
 */
private fun KmType.eraseRawKotlinArguments(supertypeClass: KmClass?) {
    val typeParameters = supertypeClass?.typeParameters
    if (typeParameters?.size != arguments.size) return
    arguments.forEachIndexed { index, argument ->
        val type = argument.type ?: return@forEachIndexed
        val erasure = rawErasure(typeParameters[index], typeParameters)
        if (erasure != null) {
            erasure.annotations += KmAnnotation(JAVA_ERASURE_MARKER, emptyMap())
            arguments[index] = KmTypeProjection(argument.variance, erasure)
        } else {
            type.annotations += KmAnnotation(JAVA_INEXACT_ERASURE_MARKER, emptyMap())
        }
    }
}

/**
 * The type kotlinc erases the [typeParameter] of a raw type to, among the [typeParameters] of its class,
 * its first bound, nullable like it, also when the other ones are not, through the bound of a type parameter,
 * like `CharSequence?` of `B` of `<A : CharSequence?, B : A>`, of its type arguments erased as well,
 * like `List<CharSequence>` of `T : List<A>` of `<A : CharSequence, T : List<A>>`,
 * but a star projection of a type parameter erased already, like `Comparable<*>` of `T : Comparable<T>`,
 * or `null` when it is not told exactly, like of an inner class of a generic class, like `Outer<String>.Inner`.
 */
private fun rawErasure(typeParameter: KmTypeParameter, typeParameters: List<KmTypeParameter>, visited: Set<Int> = emptySet()): KmType? {
    val erasing = visited + typeParameter.id
    fun KmType.erased(): KmType? {
        if (outerType != null) return null
        val erasedArguments = arguments.map { argument ->
            val type = argument.type ?: return@map argument
            when (val classifier = type.classifier) {
                is KmClassifier.Class -> KmTypeProjection(argument.variance, type.erased() ?: return null)
                is KmClassifier.TypeParameter -> if (classifier.id in erasing) KmTypeProjection.STAR else {
                    val other = typeParameters.find { it.id == classifier.id } ?: return null
                    val erasure = rawErasure(other, typeParameters, erasing) ?: return null
                    if (type.isNullable) erasure.isNullable = true
                    KmTypeProjection(argument.variance, erasure)
                }
                is KmClassifier.TypeAlias -> return null
            }
        }
        return copy(arguments = erasedArguments).also { it.annotations.clear() }
    }
    val bound = typeParameter.upperBounds.firstOrNull() ?: return classType("kotlin/Any", nullable = true)
    return when (val classifier = bound.classifier) {
        is KmClassifier.Class -> bound.erased()
        is KmClassifier.TypeParameter -> {
            if (classifier.id in erasing) return null
            val other = typeParameters.find { it.id == classifier.id } ?: return null
            rawErasure(other, typeParameters, erasing)?.also { type -> if (bound.isNullable) type.isNullable = true }
        }
        is KmClassifier.TypeAlias -> null
    }
}

/**
 * This function of a Kotlin class as the compiler sees it on a class reaching its class through a raw supertype of a Java class,
 * like the `fun <U> conv(t: T, u: U): U` of a `Base<T>`, extended raw by a Java class: its own type parameters,
 * still declared, erased as well, see [rawErasure], in the types of its value parameters, its receiver, and its return type,
 * like `conv(t: Any?, u: Any?): Any?`, while the type parameters of its class are erased by the type arguments of the supertype,
 * see [eraseRawKotlinArguments], or `null` when it declares none, or one is not told exactly.
 */
internal fun KmFunction.rawlyErased(): KmFunction? {
    if (typeParameters.isEmpty()) return null
    val erasures = typeParameters.associate { it.id to (rawErasure(it, typeParameters) ?: return null) }
    return withValueParameterTypes { it.substituted(erasures) }.also { erased ->
        erased.receiverParameterType = receiverParameterType?.substituted(erasures)
        erased.returnType = returnType.substituted(erasures)
    }
}

/**
 * The marker of an erased type argument of a raw Kotlin supertype of a Java class, see [eraseRawKotlinArguments], never rendered,
 * the type kotlinc erases it to, not a platform type.
 */
internal const val JAVA_ERASURE_MARKER = "com/xemantic/kotlin/introspection/JavaErasure"

/**
 * Whether this type is an erased type argument of a raw Kotlin supertype, see [JAVA_ERASURE_MARKER].
 */
internal val KmType.isJavaErasure: Boolean get() = annotations.any { it.className == JAVA_ERASURE_MARKER }

/**
 * The marker of a type argument of a class, of a supertype of a Java class, annotated as not nullable, see [enhanceSupertypeArguments],
 * never rendered, not a platform type, like the `String` of `Base<@NotNull String>`, see #382.
 */
internal const val JAVA_NOT_NULL_MARKER = "com/xemantic/kotlin/introspection/JavaNotNull"

/**
 * Whether this type is a type argument of a supertype of a Java class annotated as not nullable, see [JAVA_NOT_NULL_MARKER].
 */
internal val KmType.isJavaNotNull: Boolean get() = annotations.any { it.className == JAVA_NOT_NULL_MARKER }

/**
 * The marker of an erased type argument of a raw Kotlin supertype of a Java class not told exactly, see [eraseRawKotlinArguments],
 * never rendered, a platform type, like on kotlin-reflect, its supertype reached through a Java class
 * left out next to another one, see `keptSupertypes`.
 */
internal const val JAVA_INEXACT_ERASURE_MARKER = "com/xemantic/kotlin/introspection/JavaInexactErasure"

/**
 * Marks this type, of the [javaType], when it is a raw type, and its type arguments, also the nested ones,
 * also the bounds of the wildcards, like `Map` of `List<? extends Map>`, and the components of the arrays,
 * like `Map` of `Map[]`, or of `List<Map>[]`, as [JAVA_RAW_MARKER],
 * which kotlin-reflect tells by the erasures of their bounds, like `Map<Any?, Any?>`, see [isJavaRaw].
 */
private fun KmType.markRawTypeArguments(javaType: Type) {
    when (javaType) {
        is Class<*> -> when {
            javaType.isArray -> arguments.firstOrNull()?.type?.markRawTypeArguments(javaType.componentType)
            javaType.typeParameters.isNotEmpty() && arguments.isNotEmpty() -> annotations += KmAnnotation(JAVA_RAW_MARKER, emptyMap())
        }
        is ParameterizedType -> javaType.actualTypeArguments.forEachIndexed { index, argument ->
            arguments.getOrNull(index)?.type?.markRawTypeArguments(argument)
        }
        is GenericArrayType -> arguments.firstOrNull()?.type?.markRawTypeArguments(javaType.genericComponentType)
        // the type of the projection is the bound of the wildcard, the lower one of ? super, or else the upper one
        is WildcardType -> (javaType.lowerBounds.firstOrNull() ?: javaType.upperBounds.firstOrNull())
            ?.let { markRawTypeArguments(it) }
    }
}

/**
 * The marker of a raw type in a type argument of a Java supertype, see [markRawTypeArguments], never rendered,
 * seen by Kotlin as flexible from its erasure to its star projection, like `(MutableMap<Any?, Any?>..Map<*, *>?)`.
 */
internal const val JAVA_RAW_MARKER = "com/xemantic/kotlin/introspection/JavaRaw"

/**
 * Whether this type is a raw type of a Java supertype, see [JAVA_RAW_MARKER].
 */
internal val KmType.isJavaRaw: Boolean get() = annotations.any { it.className == JAVA_RAW_MARKER }

/**
 * The marker of a platform type of Java nested in the type of a value parameter of a Java method, never rendered,
 * like the `String!` of `Array<(out) String!>!`, or the `Int!` of `(Mutable)Collection<Int!>!`,
 * accepting both nullabilities, unless its nullability is told, see [unmarkPlatformType],
 * kept through substitution, like for the `T!` of `T[]` given `String`, see [KmType.substituted],
 * and rendered nullable in a covariant position, see [widenedParameterType].
 */
internal const val JAVA_PLATFORM_MARKER = "com/xemantic/kotlin/introspection/JavaPlatform"

/**
 * Whether this type is a platform type nested in the type of a value parameter of a Java method, see [JAVA_PLATFORM_MARKER].
 */
internal val KmType.isJavaPlatform: Boolean get() = annotations.any { it.className == JAVA_PLATFORM_MARKER }

/**
 * The marker of a Java array in the type of a value parameter of a Java method, never rendered,
 * like `String[]`, seen by Kotlin as flexible from invariant to covariant, like `Array<(out) String!>!`,
 * rendered covariant, see [widenedParameterType].
 */
private const val JAVA_FLEXIBLE_ARRAY_MARKER = "com/xemantic/kotlin/introspection/JavaFlexibleArray"

// also a Java array of the signature of a Java class given for a type parameter, see JAVA_ARRAY_MARKER
private val KmType.isJavaFlexibleArray: Boolean
    get() = annotations.any { it.className == JAVA_FLEXIBLE_ARRAY_MARKER || it.className == JAVA_ARRAY_MARKER }

// also a platform type of the signature of a Java class given for a type parameter, flexible up to its nullable type,
// see javaSignatureType
private val KmType.isRenderedPlatform: Boolean get() = isJavaPlatform || flexibleTypeUpperBound?.type?.isNullable == true

/**
 * The marker of the type of a value parameter of a Java method, as written in its signature, never rendered,
 * whose collection type kotlinc checks a mutable value against, unlike a collection type of a Kotlin member, or a type argument
 * a Java class gives for its type parameter, see [widenedParameterType].
 */
private const val JAVA_PARAMETER_MARKER = "com/xemantic/kotlin/introspection/JavaParameter"

private val KmType.isJavaParameter: Boolean get() = annotations.any { it.className == JAVA_PARAMETER_MARKER }

private fun KmType.mark(marker: String) {
    if (annotations.none { it.className == marker }) annotations += KmAnnotation(marker, emptyMap())
}

/**
 * Marks the types nested in this type of a value parameter of a Java method, converted from the [javaType],
 * see [toKmJavaFunction], as kotlinc sees them, platform types, see [JAVA_PLATFORM_MARKER], but a primitive type,
 * and a type variable the [isGivenTypeVariable] tells as given, see [givenTypeVariableNames],
 * before the nullability annotations tell some of them, see [enhanceJavaNullability], unless only [isMarkingArrays],
 * and the Java arrays, see [JAVA_FLEXIBLE_ARRAY_MARKER], like of one described by kotlin-reflect, see [toKmFunction].
 */
private fun KmType.markJavaPlatformTypes(
    javaType: Type,
    isNested: Boolean = false,
    isMarkingArrays: Boolean = false,
    isGivenTypeVariable: (Type) -> Boolean
) {
    val isPlatform = isNested && !isMarkingArrays && !(javaType is Class<*> && javaType.isPrimitive) && !isGivenTypeVariable(javaType)
    if (isPlatform) mark(JAVA_PLATFORM_MARKER)
    if (!isNested && javaType is ParameterizedType) mark(JAVA_PARAMETER_MARKER)
    when (javaType) {
        is Class<*> -> if (javaType.isArray && !javaType.componentType.isPrimitive && classifier == ARRAY_CLASS) {
            mark(JAVA_FLEXIBLE_ARRAY_MARKER)
            arguments.singleOrNull()?.type?.markJavaPlatformTypes(javaType.componentType, isNested = true, isMarkingArrays, isGivenTypeVariable)
        }
        is GenericArrayType -> if (classifier == ARRAY_CLASS) {
            mark(JAVA_FLEXIBLE_ARRAY_MARKER)
            arguments.singleOrNull()?.type?.markJavaPlatformTypes(javaType.genericComponentType, isNested = true, isMarkingArrays, isGivenTypeVariable)
        }
        is ParameterizedType -> javaType.actualTypeArguments.forEachIndexed { index, argument ->
            val type = arguments.getOrNull(index)?.type ?: return@forEachIndexed
            // the type of the projection is the bound of the wildcard, the lower one of ? super, or else the upper one
            val bound = if (argument !is WildcardType) argument else argument.lowerBounds.firstOrNull() ?: argument.upperBounds.firstOrNull()
            bound?.let { type.markJavaPlatformTypes(it, isNested = true, isMarkingArrays, isGivenTypeVariable) }
        }
    }
}

private val ARRAY_CLASS = KmClassifier.Class("kotlin/Array")

/**
 * A copy of this type, and of the types nested in it, rendered as without the platform types of Java, see [widenedParameterType],
 * or this very type when it tells none.
 */
internal fun KmType.withoutPlatformMarks(): KmType {
    val isMarked = isJavaPlatform || isJavaFlexibleArray || flexibleTypeUpperBound != null
    var isChanged = false
    val arguments = arguments.map { argument ->
        val type = argument.type ?: return@map argument
        val plain = type.withoutPlatformMarks()
        if (plain === type) argument else KmTypeProjection(argument.variance, plain).also { isChanged = true }
    }
    if (!isMarked && !isChanged) return this
    return copy(arguments = arguments).also { type ->
        type.flexibleTypeUpperBound = null
        type.annotations.removeAll {
            it.className == JAVA_PLATFORM_MARKER || it.className == JAVA_FLEXIBLE_ARRAY_MARKER || it.className == JAVA_ARRAY_MARKER
        }
    }
}

/**
 * This type of a value parameter as rendered, the widest type kotlinc accepts for its platform types of Java (#431),
 * see [JAVA_PLATFORM_MARKER], or this very type when it takes none:
 * a Java array covariant, see [JAVA_FLEXIBLE_ARRAY_MARKER], like `Array<out String?>` of `Array<(out) String!>`,
 * and a platform type nullable where it is nested in covariant positions only, of a covariant Java array,
 * or of a read-only collection type, see [COVARIANT_COLLECTION_ARGUMENTS], like `Collection<Int?>` of `(Mutable)Collection<Int!>`,
 * as an invariant position, like the key of `Map<String!, Int!>`, takes both nullabilities, which no Kotlin type tells,
 * but where kotlinc checks a value of a mutable collection type against the lower bound of the flexible type,
 * the collection type of the signature of a Java method, see [JAVA_PARAMETER_MARKER], and the types nested in it,
 * the element of a collection the [isWidenedElement] tells not, like of a class which is not final,
 * like the `Any!` of `(Mutable)List<Any!>`, which kotlinc takes as its lower bound for a mutable collection, rejecting a
 * `MutableList<Int?>` as a "Java type mismatch", which a `List<Any?>` would show as taken, unlike for `(Mutable)List<out Any!>`,
 * and an array the [isCovariantlyExact] tells not, invariant, see [isInvariantParameter].
 * The type of the elements of a vararg, the [isVarargElement], an element of a Java array, is not checked so.
 */
internal fun KmType.widenedParameterType(
    isVarargElement: Boolean = false,
    isInvariantParameter: (type: KmType, index: Int) -> Boolean = { _, _ -> false },
    isWidenedElement: (KmType) -> Boolean = { true }
): KmType = widenedParameterType(
    isMutableChecked = !isVarargElement && isJavaParameter && isMutableCheckedCollection,
    isInvariantArray = false,
    ElementTypes(isWidenedElement, isInvariantParameter)
)

/**
 * The elements of collections and arrays [widenedParameterType] widens: the ones the [isWidenedElement] tells,
 * like of a final class, and the type parameters of a class the [isInvariantParameter] tells invariant, by their indices,
 * like the `T` of a Java class, or of `Array<T>`, whose type, given any type argument, shows as taken only the type itself.
 */
private class ElementTypes(val isWidenedElement: (KmType) -> Boolean, val isInvariantParameter: (type: KmType, index: Int) -> Boolean)

/**
 * The [widenedParameterType] of this type nested in the type of a value parameter, in the type arguments of a collection type
 * kotlinc checks a mutable value against, when [isMutableChecked], like the ones of the `(Mutable)List<Array<(out) Any!>!>!`
 * of a `List<Object[]>`, which takes a `MutableList<Array<out Any?>>`, but rejects a `MutableList<Array<Int>>`,
 * as kotlinc compares them as they are, but for the flexibility of the platform types, and of the mutability of collection types,
 * up to an `out` projection, like the `(Mutable)List<out Array<(out) Any!>!>!` of a `List<? extends Object[]>`,
 * and only at the top of the type of the value parameter of a Java method, see [JAVA_PARAMETER_MARKER],
 * not of a Kotlin member, also given a Java collection type for a type parameter, like `List<T>` given `Object[]`,
 * whose mutable values kotlinc takes of the subtypes, as in an element of a Java array, of a vararg,
 * or of an `Iterable`, whose mutable type is covariant, like `MutableIterable<out T>`, like a `MutableIterable<MutableList<Array<Int>>>` for the `(Mutable)Iterable<(Mutable)List<Array<(out) Any!>!>!>!`
 * of an `Iterable<List<Object[]>>` (#441).
 */
private fun KmType.widenedParameterType(
    isMutableChecked: Boolean,
    isInvariantArray: Boolean,
    elements: ElementTypes
): KmType {
    val classifier = classifier as? KmClassifier.Class ?: return this
    val isFlexibleArray = isJavaFlexibleArray
    val covariant = if (isFlexibleArray) setOf(0) else COVARIANT_COLLECTION_ARGUMENTS[classifier.name] ?: return this
    var isWidened = false
    val widened = arguments.mapIndexed { index, argument ->
        val type = argument.type
        if (type == null || index !in covariant || argument.variance == KmVariance.IN) return@mapIndexed argument
        val isArgumentChecked = isMutableChecked && argument.variance != KmVariance.OUT
        // an array of elements a covariant array would show as taken with their subtypes, in a checked position, stays invariant,
        // like the Array<String?> of List<@Nullable String[]>, a (Mutable)List<Array<(out) String?>!>, for which kotlinc rejects
        // a MutableList<Array<String>> as a "Java type mismatch", or the Array<Any> of List<Object[]>,
        // and the arrays nested in it, but not the ones of a collection type nested in it, checked on their own
        val isElementInvariantArray = if (isFlexibleArray) isInvariantArray else
            isArgumentChecked && type.isJavaFlexibleArray && !type.isCovariantlyExact(elements)
        val widenedType = type.widenedParameterType(isArgumentChecked, isElementInvariantArray, elements).let { nested ->
            // but the element of an invariant array, like the Array<String?>! of Array<(out) Array<(out) String?>!>, taking either
            if (!nested.isRenderedPlatform || nested.isNullable || nested.isDefinitelyNonNull || (isFlexibleArray && isInvariantArray) ||
                (!isFlexibleArray && isArgumentChecked && !elements.isWidenedElement(nested))
            ) {
                nested
            } else {
                nested.copy().also { it.isNullable = true }
            }
        }
        val variance = if (isFlexibleArray && !isInvariantArray) KmVariance.OUT else argument.variance
        if (widenedType === type && variance == argument.variance) argument else {
            isWidened = true
            KmTypeProjection(variance, widenedType)
        }
    }
    return if (isWidened) copy(arguments = widened) else this
}

// whether this collection type is one kotlinc checks a mutable value against, see widenedParameterType,
// not an Iterable or an Iterator, whose mutable types are covariant, like MutableIterable<out T>
private val KmType.isMutableCheckedCollection: Boolean
    get() = !isJavaFlexibleArray && (classifier as? KmClassifier.Class)?.name.let {
        it in COVARIANT_COLLECTION_ARGUMENTS && it != "kotlin/collections/Iterable" && it != "kotlin/collections/Iterator"
    }

/**
 * Whether a covariant Java array of elements of this type, in a position kotlinc checks a mutable value against,
 * see [widenedParameterType], shows as taken only the types kotlinc takes, see [isExactElement].
 */
private fun KmType.isCovariantlyExact(elements: ElementTypes): Boolean =
    arguments.all { argument -> argument.type?.isExactElement(elements) ?: false }

/**
 * Whether this type, of a covariant position, shows as taken only the types kotlinc takes for it in a checked position,
 * see [widenedParameterType]: not a type told nullable, like the `String?` of `@Nullable String[]`, whose array of `String`
 * kotlinc rejects, nor of a class which is not final, like the `Any` of `Object[]`, whose array of `Int` kotlinc rejects,
 * also of a collection type, like the `List<String>` of `List<String>[]`, whose array of `ArrayList<String>` kotlinc rejects,
 * but a type the [ElementTypes.isWidenedElement] tells, like of a final class, or a Java array of such types,
 * also of such type arguments, or any of an invariant type parameter, like the `Array<String?>` of a Kotlin class,
 * but not of a star projection, or an `out` one, like the `Class<*>` of `Class<?>`, or the `Class<out Int>`
 * of `Class<? extends Integer>`, whose array of `Class<String>`, or of `Class<Int>`, kotlinc rejects (#441).
 */
private fun KmType.isExactElement(elements: ElementTypes): Boolean = !isNullable && when {
    isJavaFlexibleArray -> isCovariantlyExact(elements)
    arguments.isEmpty() -> elements.isWidenedElement(this)
    else -> elements.isWidenedElement(copy(arguments = emptyList())) && arguments.withIndex().all { (index, argument) ->
        val type = argument.type
        when {
            type == null || argument.variance != KmVariance.INVARIANT -> false
            classifier == ARRAY_CLASS || elements.isInvariantParameter(this, index) -> true
            else -> type.isExactElement(elements)
        }
    }
}

/**
 * Projects the star projection at the [path] of the type arguments of this type, see [toKmJavaClassHeader],
 * as `out Any`, of a wildcard bounded by `Object`.
 */
private fun KmType.projectObjectWildcard(path: List<Int>) {
    val type = path.dropLast(1).fold(this as KmType?) { type, index -> type?.arguments?.getOrNull(index)?.type } ?: return
    val index = path.last()
    if (index < type.arguments.size && type.arguments[index].type == null) {
        type.arguments[index] = KmTypeProjection(KmVariance.OUT, classType("kotlin/Any"))
    }
}

/**
 * The declaration of this class in the Kotlin metadata, named [name], without its members and constructors,
 * of its [supertypes], given the type parameters of the class,
 * numbered after the [outerTypeParameterNames] of an inner Java class, see [ReflectedTypeParameters.javaClassTypeParameters].
 */
private fun KClass<*>.toKmClassHeader(
    name: String,
    outerTypeParameterNames: List<String> = emptyList(),
    isInner: Boolean = false,
    supertypes: (ReflectedTypeParameters) -> List<KmType>
): KmClass {
    val kmClass = KmClass()
    kmClass.name = name
    kmClass.isInner = isInner
    kmClass.kind = if (java.isInterface) ClassKind.INTERFACE else ClassKind.CLASS
    kmClass.visibility = Visibility.PUBLIC
    kmClass.modality = when {
        isAbstract || java.isInterface -> Modality.ABSTRACT
        isOpen -> Modality.OPEN
        else -> Modality.FINAL
    }
    this.typeParameters.mapIndexedTo(kmClass.typeParameters) { index, typeParameter ->
        KmTypeParameter(typeParameter.name, outerTypeParameterNames.size + index, typeParameter.variance.toKmVariance())
    }
    val typeParameters = ReflectedTypeParameters.javaClassTypeParameters(outerTypeParameterNames, kmClass.typeParameters)
    this.typeParameters.zip(kmClass.typeParameters) { typeParameter, kmTypeParameter ->
        // like the implicit Any! bound of a Java type parameter, which admits nullable type arguments, see [toKmTypeParameter]
        typeParameter.upperBounds.mapTo(kmTypeParameter.upperBounds) { it.toKmType(typeParameters, platformAsNullable = true) }
    }
    kmClass.supertypes += supertypes(typeParameters)
    return kmClass
}

/**
 * The declaration of this function in the Kotlin metadata, as kotlin-reflect describes it,
 * where the type parameters of its class are the [typeParameters], see [ReflectedTypeParameters],
 * of a Java method of the nullability its annotations tell in the class file, see [enhanceJavaNullability].
 */
@OptIn(ExperimentalContextParameters::class)
internal fun KFunction<*>.toKmFunction(typeParameters: ReflectedTypeParameters): KmFunction {
    val scope = typeParameters.withOwn(this.typeParameters)
    val function = KmFunction(name)
    function.visibility = reflectedVisibility(visibility)
    function.modality = reflectedModality(this)
    function.isOperator = isOperator
    function.isInfix = isInfix
    function.isInline = isInline
    function.isExternal = isExternal
    function.isSuspend = isSuspend
    function.typeParameters += this.typeParameters.map { it.toKmTypeParameter(scope) }
    parameters.contextParametersTo(function.contextParameters, scope)
    function.receiverParameterType = parameters.extensionReceiverType(scope)
    // a member of a JDK class might take the type parameters of its class as in Kotlin, like `addFirst` of `java.util.List`,
    // see isNotNullClassTypeParameter, while a member of another Java class takes them as platform types,
    // like the override of `merge` of a `MyMap<K, V> extends HashMap<K, V>`, taking `K!`
    val method = lazy(LazyThreadSafetyMode.NONE) { reflectedValue(default = null) { javaMethod } }
    // the names of its own type parameters which a Java method takes as given, see givenTypeVariableNames
    val givenTypeVariables = lazy(LazyThreadSafetyMode.NONE) {
        if (this.typeParameters.isEmpty()) emptySet() else {
            method.value?.let { reflectedValue(default = emptySet()) { givenTypeVariableNames(it) } }.orEmpty()
        }
    }
    parameters.filter { it.kind == KParameter.Kind.VALUE }.withIndex().mapTo(function.valueParameters) { (position, parameter) ->
        val isNotNullClassTypeParameter = lazy(LazyThreadSafetyMode.NONE) {
            method.value?.let { reflectedValue(default = true) { isNotNullClassTypeParameter(it, position) } } ?: true
        }
        parameter.toKmValueParameter(position, scope, ownTypeParameters = this.typeParameters, isNotNullClassTypeParameter, givenTypeVariables)
    }
    if (method.value?.let { reflectedValue(default = false) { isComparableJavaMethod(it) } } == true) {
        function.valueParameters.single().type.isNullable = true
    }
    // told only when kotlin-reflect describes a value parameter of a reference type as not nullable
    method.value?.takeIf { javaMethod ->
        function.valueParameters.withIndex().any { (position, parameter) ->
            !parameter.type.isNullable && javaMethod.parameterTypes.getOrNull(position)?.isPrimitive == false
        }
    }?.let { javaMethod ->
        val positions = reflectedValue(default = emptySet()) { platformPositions(javaMethod) }
        positions.forEach { function.valueParameters.getOrNull(it)?.type?.isNullable = true }
        // or by the types of the JDK method it overrides, see takesInheritedJdkEnhancement
        val values = parameters.filter { it.kind == KParameter.Kind.VALUE }
        if (reflectedValue(default = false) { takesInheritedJdkEnhancement(javaMethod) }) {
            function.valueParameters.forEachIndexed { position, parameter ->
                val type = values.getOrNull(position)?.type ?: return@forEachIndexed
                if (!parameter.type.isNullable && !type.isMarkedNullable && !type.isPlatformNullable &&
                    javaMethod.parameterTypes.getOrNull(position)?.isPrimitive == false &&
                    !(javaMethod.isVarArgs && position == javaMethod.parameterCount - 1)
                ) {
                    parameter.type.isNullable = true
                }
            }
        }
    }
    // and when it describes one as nullable, which K2 takes as not nullable, see notNullGivenPositions
    method.value?.takeIf { javaMethod ->
        function.valueParameters.withIndex().any { (position, parameter) ->
            parameter.type.isNullable && javaMethod.parameterTypes.getOrNull(position)?.isPrimitive == false
        }
    }?.let { javaMethod ->
        val positions = reflectedValue(default = emptySet()) { notNullGivenPositions(javaMethod) }
        positions.forEach { function.valueParameters.getOrNull(it)?.type?.isNullable = false }
    }
    function.returnType = returnType.toKmType(scope)
    enhanceDefinitelyNotNull(function)
    enhanceNullableReturn(function)
    // the Java arrays of a Java method, flexible, which the subtyping of kotlin-reflect does not tell, see markJavaPlatformTypes
    method.value?.takeUnless { it.declaringClass.isKotlinClass }?.let { javaMethod ->
        reflectedValue(default = Unit) {
            val types = javaMethod.genericParameterTypes.takeIf { it.size == function.valueParameters.size } ?: return@reflectedValue
            function.valueParameters.forEachIndexed { position, parameter ->
                parameter.type.markJavaPlatformTypes(types[position], isMarkingArrays = true) { false }
                if (javaMethod.isVarArgs && position == types.lastIndex) {
                    val elementType = (types[position] as? GenericArrayType)?.genericComponentType ?: (types[position] as? Class<*>)?.componentType
                    if (elementType != null) parameter.varargElementType?.markJavaPlatformTypes(elementType, isMarkingArrays = true) { false }
                }
            }
        }
    }
    // the projections kotlin-reflect drops, see restoreJavaProjections
    method.value?.takeUnless { it.declaringClass.isKotlinClass }?.let { javaMethod ->
        reflectedValue(default = Unit) { restoreJavaProjections(javaMethod, function) }
        reflectedValue(default = Unit) { takeOverriddenMutableCollections(javaMethod, function) }
    }
    // the annotations win over the enhancements of the JDK methods overridden, like the @NotNull of a get() of a WeakReference
    method.value?.let { enhanceJavaNullability(it, function) }
    // but a value parameter of nullabilities which disagree is a platform type, see clashingNullabilityPositions
    method.value?.let { javaMethod ->
        reflectedValue(default = emptySet()) { clashingNullabilityPositions(javaMethod) }.forEach {
            function.valueParameters.getOrNull(it)?.type?.markNullable(isNullable = true)
        }
    }
    return function
}

/**
 * Restores in the types of the [function], converted from this function, of the Java [method], see [toKmFunction],
 * of its value parameters, its return type, and the bounds of its type parameters,
 * what kotlin-reflect leaves out of the types of the method, unlike kotlinc, see [restoreJavaProjections].
 */
private fun KFunction<*>.restoreJavaProjections(method: Method, function: KmFunction) {
    val values = parameters.filter { it.kind == KParameter.Kind.VALUE }
    val javaTypes = method.genericParameterTypes
    if (values.size == javaTypes.size && values.size == function.valueParameters.size) {
        values.forEachIndexed { position, parameter ->
            function.valueParameters[position].type.restoreJavaProjections(parameter.type, javaTypes[position])
        }
    }
    function.returnType.restoreJavaProjections(returnType, method.genericReturnType)
    val javaTypeParameters = method.typeParameters
    if (typeParameters.size == javaTypeParameters.size && typeParameters.size == function.typeParameters.size) {
        typeParameters.forEachIndexed { index, typeParameter ->
            val bounds = typeParameter.upperBounds
            val javaBounds = javaTypeParameters[index].bounds
            val kmBounds = function.typeParameters[index].upperBounds
            if (bounds.size == javaBounds.size && bounds.size == kmBounds.size) {
                bounds.forEachIndexed { position, bound -> kmBounds[position].restoreJavaProjections(bound, javaBounds[position]) }
            }
        }
    }
}

/**
 * Restores in this type, converted from the [kType] kotlin-reflect describes of the [javaType] of a Java method,
 * what kotlin-reflect 2.5 leaves out, unlike kotlinc:
 * a projection of the variance its type parameter declares, which it drops as redundant,
 * like the `in` of `Comparable<? super T>`, which kotlinc keeps, `Comparable<in T!>`,
 * or the `out` of `Iterable<? extends Tree>`, `(Mutable)Iterable<out Tree!>`,
 * and the star projection of a bounded type parameter of a raw type nested in it, see [toRawTypeArgument],
 * like the `Enum<*>` of `Class<? extends Enum>`, which it describes as `Enum<Enum<*>>`, and kotlinc as `(Enum<Enum<*>>..Enum<*>?)`.
 */
private fun KmType.restoreJavaProjections(kType: KType, javaType: Type) {
    when (javaType) {
        is ParameterizedType -> {
            val typeParameters = (kType.classifier as? KClass<*>)?.typeParameters.orEmpty()
            javaType.actualTypeArguments.forEachIndexed { index, argument ->
                val projection = arguments.getOrNull(index) ?: return@forEachIndexed
                val type = projection.type ?: return@forEachIndexed
                val kArgument = kType.arguments.getOrNull(index)?.type ?: return@forEachIndexed
                if (argument is WildcardType) {
                    val lowerBound = argument.lowerBounds.firstOrNull()
                    val bound = lowerBound ?: argument.upperBounds.firstOrNull() ?: return@forEachIndexed
                    val variance = if (lowerBound != null) KmVariance.IN else KmVariance.OUT
                    val declared = typeParameters.getOrNull(index)?.variance?.toKmVariance()
                    if (projection.variance == KmVariance.INVARIANT && bound != Any::class.java && declared == variance) {
                        arguments[index] = KmTypeProjection(variance, type)
                    }
                    type.restoreJavaProjections(kArgument, bound)
                } else {
                    type.restoreJavaProjections(kArgument, argument)
                }
            }
        }
        is GenericArrayType -> if (classifier == ARRAY_CLASS) {
            val kComponent = kType.arguments.singleOrNull()?.type ?: return
            arguments.singleOrNull()?.type?.restoreJavaProjections(kComponent, javaType.genericComponentType)
        }
        is Class<*> -> when {
            javaType.isArray -> if (classifier == ARRAY_CLASS && !javaType.componentType.isPrimitive) {
                val kComponent = kType.arguments.singleOrNull()?.type ?: return
                arguments.singleOrNull()?.type?.restoreJavaProjections(kComponent, javaType.componentType)
            }
            javaType.typeParameters.size == arguments.size -> javaType.typeParameters.forEachIndexed { index, typeVariable ->
                if (typeVariable.toRawTypeArgument() == KmTypeProjection.STAR) arguments[index] = KmTypeProjection.STAR
            }
        }
    }
}

/**
 * Whether the [method] is the `compareTo` of a Java class implementing `java.lang.Comparable`, like the one of `java.io.File`,
 * which kotlin-reflect describes taking its type argument as not nullable, like `compareTo(other: File)`,
 * though K2 takes it as a platform type, like `File!`, so that `compareTo(null)` compiles,
 * unlike the one of the JVM class of a built-in type, like `compareTo(other: String)` of `java.lang.String`.
 */
private fun isComparableJavaMethod(method: Method): Boolean {
    if (method.name != "compareTo" || method.parameterCount != 1 || method.parameterTypes[0].isPrimitive) return false
    val declaringClass = method.declaringClass
    return Comparable::class.java.isAssignableFrom(declaringClass) &&
        declaringClass.kotlin.qualifiedName == declaringClass.canonicalName
}

/**
 * The positions of the value parameters of the [method], of a class not of the JDK, of reference types,
 * which K2 takes as platform types, like `Int!`, though kotlin-reflect describes them as not nullable,
 * by the types of a member of a supertype it takes the [method] for an override of, matched by their Kotlin types,
 * like the `Int` of the `put(key: Int)` of a Kotlin interface for `put(Integer)`, while the [method] does not inherit them:
 * - all of them, when the [method] overrides none of the Kotlin members on the JVM, as their JVM descriptors differ,
 *   like `put(Integer)` the `put(I)` of `put(key: Int)`, also deprecated as hidden, or the `put(int)` of a Java superclass,
 *   or as K2 tells a boxed type from the primitive type a Kotlin class gives, like `put(Integer)` the `put(t: T)` of `IntPut : GenericPut<Int>`,
 *   see [overriddenKotlinMethods],
 *   or overrides a Java method only, like the one of a Java interface, though kotlin-reflect still takes the types of the other one,
 *   or `put(Integer, String, Integer)` the `put(ILjava/lang/String;I)` of `put(a: Int, b: String, c: Int)`,
 *   also its `String`, so that `put(null, null, null)` compiles,
 * - or the ones of a type parameter of the class of the Kotlin members it overrides, whose type argument a Java class gives,
 *   a platform type, like the `T` of `put(t: T)` of `GenericPut<T>`, which a Java class implements as `GenericPut<Integer>`,
 *   through the bridge javac generates, see [jvmDescriptorsOf], or as `GenericPut<T>` of its own type parameter, see [isJavaTypeArgument].
 */
private fun platformPositions(method: Method): Set<Int> {
    val declaringClass = method.declaringClass
    if (declaringClass.isJdkClass) return emptySet()
    val parameterTypes = method.parameterTypes
    // a vararg array is never null, see toKmValueParameter
    val references = parameterTypes.indices.filterTo(HashSet()) { position ->
        !parameterTypes[position].isPrimitive && !(method.isVarArgs && position == parameterTypes.lastIndex)
    }
    if (references.isEmpty()) return emptySet()
    val matched = methodsMatchedByKotlinTypes(method)
    // kotlin-reflect takes the types of a Kotlin member, or the primitive ones of a Java member, like the int of put(int),
    // while the other ones of a Java member are platform types anyway
    if (matched.none { inherited ->
            inherited.declaringClass.isKotlinClass ||
                inherited.parameterTypes.indices.any { inherited.parameterTypes[it].isPrimitive && it in references }
        }
    ) {
        return emptySet()
    }
    val overridden = joinPicks(method, overriddenKotlinMethods(method, matched))
    return references.filterTo(HashSet()) { position ->
        overridden.all { inherited ->
            val type = typeVariableParameterOf(inherited, position, declaringClass, overridden)
            val typeClass = type?.genericDeclaration as? Class<*>
            typeClass != null && isJavaTypeArgument(declaringClass, typeClass, typeClass.typeParameters.indexOf(type))
        }
    }
}

/**
 * Whether the [method], of a Java class not of the JDK, overrides a JDK method K2 enhances,
 * see [NOT_NULL_PARAMETER_JDK_METHODS], [ENHANCED_RETURN_JDK_METHODS] and [DEFINITELY_NOT_NULL_JDK_TYPES],
 * like `accept(T)` of `java.util.function.Consumer`, but no Kotlin member, which kotlin-reflect takes the types of,
 * see [platformPositions]: kotlin-reflect 2.5 describes it by the enhanced types of the JDK method,
 * like `accept(value: T)`, while K2 takes its own ones, platform types, like `accept(value: T!)`, so that `accept(null)` compiles.
 */
private fun takesInheritedJdkEnhancement(method: Method): Boolean {
    val declaringClass = method.declaringClass
    if (declaringClass.isJdkClass || declaringClass.isKotlinClass) return false
    val matched = methodsMatchedByKotlinTypes(method)
    return matched.none { it.declaringClass.isKotlinClass } && matched.any { inherited ->
        val inheritedClass = inherited.declaringClass
        // but of a JDK interface described as a built-in type, like `merge` of `java.util.Map`, whose overrides K2 enhances alike
        inheritedClass.isJdkClass && inheritedClass.kotlin.qualifiedName == inheritedClass.canonicalName &&
            jvmSignature(inherited).let { signature ->
                signature in NOT_NULL_PARAMETER_JDK_METHODS || signature in ENHANCED_RETURN_JDK_METHODS ||
                    signature in DEFINITELY_NOT_NULL_JDK_TYPES
            }
    }
}

/**
 * The [overridden] methods of the supertypes of the class of the [method] but the ones a Kotlin class above joins with another one,
 * taking the types of that one, see [joinPick], which the [method] takes the types of, as an override of the joined member.
 */
private fun joinPicks(method: Method, overridden: List<Method>): List<Method> {
    if (overridden.size < 2) return overridden
    val kotlinSupertypes = LinkedHashSet<Class<*>>()
    val pending = ArrayDeque(listOfNotNull(method.declaringClass.superclass) + method.declaringClass.interfaces)
    while (pending.isNotEmpty()) {
        val type = pending.removeFirst()
        if (kotlinSupertypes.add(type)) pending += listOfNotNull(type.superclass) + type.interfaces
    }
    val joins = kotlinSupertypes.filter { it.isKotlinClass }
    return overridden.filter { inherited ->
        overridden.none { other ->
            other.declaringClass != inherited.declaringClass && joins.firstOrNull { join ->
                inherited.declaringClass.isAssignableFrom(join) && other.declaringClass.isAssignableFrom(join)
            }?.let { join -> joinPick(join, inherited, other) == other } == true
        }
    }
}

/**
 * The type parameter of its class the value parameter at the [position] of the [method] of a Kotlin class takes,
 * like the `T` of the `put(t: T)` of `GenericPut<T>`, also of a member deprecated as hidden, compiled as a synthetic method
 * of no generic signature, told by the Kotlin metadata of its class then, or `null` of a parameter of another type,
 * also of a hidden member a Kotlin class above the [inheriting] Java class joins with another one of the [overridden],
 * as K2 groups them around the one contributed first, of the types of either, see [isJoinedByKotlinClass].
 * The [position] is the one of the JVM method, which counts the context parameters, unlike the value parameters of the metadata,
 * which it indexes still, see [kotlinParameterType], misreading the parameters of a member with context parameters,
 * as a Java method overriding such a member is not modelled anyway.
 */
private fun typeVariableParameterOf(
    method: Method,
    position: Int,
    inheriting: Class<*>? = null,
    overridden: List<Method> = emptyList()
): TypeVariable<*>? {
    (method.genericParameterTypes.getOrNull(position) as? TypeVariable<*>)?.let { return it }
    // not told of a hidden member a Kotlin class above the [inheriting] Java class joins with another one of the [overridden],
    // which K2 groups around the one contributed first, of the types of either (#384)
    if (inheriting != null && method.isSynthetic && isJoinedByKotlinClass(inheriting, method, overridden)) return null
    // but not one taking it as nullable, like `put(t: T?)`, which accepts null whatever the type argument, see takesNullableTypeParameter
    val type = syntheticParameterType(method, position)?.takeIf { !it.isNullable }
    val id = (type?.classifier as? KmClassifier.TypeParameter)?.id ?: return null
    val index = readKmClass(method.declaringClass)?.typeParameters?.indexOfFirst { it.id == id } ?: return null
    return method.declaringClass.typeParameters.getOrNull(index)
}

/**
 * Whether a Kotlin class above the Java class [type], below the class of the [inherited] method, inherits another of the [overridden] ones,
 * joining them into one member, like `Y : JavaBase(), GenericPut<Int>, HN<Int>` the hidden `put(t: T?)` of `HN`.
 */
private fun isJoinedByKotlinClass(type: Class<*>, inherited: Method, overridden: List<Method>): Boolean {
    val visited = HashSet<Class<*>>()
    val pending = ArrayDeque(listOfNotNull(type.superclass) + type.interfaces)
    while (pending.isNotEmpty()) {
        val supertype = pending.removeFirst()
        if (!visited.add(supertype) || supertype == inherited.declaringClass) continue
        if (supertype.isKotlinClass && inherited.declaringClass.isAssignableFrom(supertype) && overridden.any { other ->
                other.declaringClass != inherited.declaringClass && other.declaringClass.isAssignableFrom(supertype)
            }
        ) {
            return true
        }
        pending += listOfNotNull(supertype.superclass) + supertype.interfaces
    }
    return false
}

/**
 * Whether the value parameter at the [position] of the [method] of a Kotlin class, deprecated as hidden, a synthetic method,
 * takes a type parameter of its class as nullable, like the `put(t: T?)` of `interface HN<T>`, which accepts null
 * whatever the type argument, see [typeVariableParameterOf].
 */
private fun takesNullableTypeParameter(method: Method, position: Int): Boolean =
    syntheticParameterType(method, position)?.let { it.isNullable && it.classifier is KmClassifier.TypeParameter } == true

// the type of the value parameter at the position of a synthetic method of a Kotlin class, as its metadata tells
private fun syntheticParameterType(method: Method, position: Int): KmType? =
    if (method.isSynthetic) kotlinParameterType(method, position) else null

/**
 * Gives the value parameters of the [function] of the Java [method] the mutable collection types
 * the Kotlin members it overrides take, see [overriddenKotlinMethods],
 * like the `MutableList<String>` of a `h(List<String>)` overriding a hidden `h(t: MutableList<String>)`,
 * as K2 enhances it, rejecting a `List<String>`, while kotlin-reflect 2.5 tells the read-only classifier, `List`,
 * of the type it renders as `MutableList<String>`.
 */
private fun takeOverriddenMutableCollections(method: Method, function: KmFunction) {
    if (method.declaringClass.isJdkClass) return
    val parameterTypes = method.parameterTypes
    val references = function.valueParameters.indices.filter { position ->
        (function.valueParameters[position].type.classifier as? KmClassifier.Class)?.name in MUTABLE_COLLECTION_TYPES &&
            parameterTypes.getOrNull(position)?.isInterface == true
    }
    if (references.isEmpty()) return
    val overridden = overriddenKotlinMethods(method, methodsMatchedByKotlinTypes(method))
    references.forEach { position ->
        val mutableName = overridden.firstNotNullOfOrNull { inherited ->
            (kotlinParameterType(inherited, position)?.classifier as? KmClassifier.Class)?.name
                ?.takeIf { it in MUTABLE_COLLECTION_TYPES.values }
        } ?: return@forEach
        val type = function.valueParameters[position].type
        if (MUTABLE_COLLECTION_TYPES[(type.classifier as KmClassifier.Class).name] == mutableName) {
            type.classifier = KmClassifier.Class(mutableName)
        }
    }
}

// the type of the value parameter at the position of a method of a Kotlin class, as its metadata tells
private fun kotlinParameterType(method: Method, position: Int): KmType? {
    if (!method.declaringClass.isKotlinClass) return null
    val kmClass = readKmClass(method.declaringClass) ?: return null
    val descriptor = AsmType.getMethodDescriptor(method)
    val function = kmClass.functions.firstOrNull { it.name == method.name && it.signature?.descriptor == descriptor } ?: return null
    return function.valueParameters.getOrNull(position)?.type?.takeIf { function.receiverParameterType == null }
}

/**
 * The positions of the value parameters of the [method], of a Java class, not annotated, of reference types,
 * which K2 takes as not nullable, though kotlin-reflect describes them as platform types, not reading the annotations
 * retained in the class file only: the ones of a type parameter of the class of each Kotlin member it overrides,
 * see [overriddenKotlinMethods], given by Java classes only, along every path, none annotated nullable,
 * and one at least annotated not null, or marked by `@NullMarked`, see [TypeArgumentGiver.Java.isPlatform],
 * or the one of the first path, when a Kotlin class joins all of them, see [TypeArgumentGiver.join], whose member takes it,
 * when the [method] is not annotated there, nor do the Java methods it overrides tell a nullability, see [javaNullabilityOf],
 * like the `Int` of the `put(t: T)` of `GenericPut<T>`, which a Java interface gives `@NotNull Integer`,
 * for the `put(Integer)` of a Java class implementing it, also next to a path giving `Integer`, so that `put(null)` does not compile.
 */
private fun notNullGivenPositions(method: Method): Set<Int> {
    val declaringClass = method.declaringClass
    if (declaringClass.isJdkClass || declaringClass.isKotlinClass) return emptySet()
    val parameterTypes = method.parameterTypes
    val own = javaNullabilities.get(declaringClass).methods[method.name + AsmType.getMethodDescriptor(method)]?.nullability
    val references = parameterTypes.indices.filter { position ->
        !parameterTypes[position].isPrimitive && !(method.isVarArgs && position == parameterTypes.lastIndex) &&
            own?.types?.get(position) == null &&
            javaNullabilityOf(method).let { it == null || (position !in it.types && position !in it.platform) }
    }
    if (references.isEmpty()) return emptySet()
    val overridden = joinPicks(method, overriddenKotlinMethods(method, methodsMatchedByKotlinTypes(method)))
    if (overridden.isEmpty()) return emptySet()
    fun TypeArgumentGiver.isNotNull() = this is TypeArgumentGiver.Java && !isNullable && !isPlatform
    return references.filterTo(HashSet()) { position ->
        val givers = overridden.map { inherited ->
            // none of a member taking a type parameter as nullable, like the put(t: T?) of NG<T>, accepting null whatever given
            if (kotlinParameterType(inherited, position)?.let { it.isNullable && it.classifier is KmClassifier.TypeParameter } == true) {
                return@filterTo false
            }
            val type = typeVariableParameterOf(inherited, position, declaringClass, overridden)
            val typeClass = type?.genericDeclaration as? Class<*> ?: return@filterTo false
            typeArgumentGivers(declaringClass, typeClass, typeClass.typeParameters.indexOf(type))
        }
        givers.all { it.isNotEmpty() && it.all { giver -> giver is TypeArgumentGiver.Java && !giver.isNullable } } &&
            // a Kotlin class joining paths has a member of its own, of the type arguments of its first path,
            // while a path through a Kotlin class joining none, like `KI : JMid<Int>`, tells its own,
            // one annotated not null of any member overridden telling the nullability, also of a hidden one
            givers.any { it.distinctBy { giver -> giver.join ?: giver }.any { giver -> giver.isNotNull() } }
    }
}

/**
 * The positions of the value parameters of the [method], of a Java class, of reference types, which K2 takes as platform types,
 * as the nullabilities it combines disagree: of its own annotation, of the Java methods it overrides, see [javaNullabilityOf],
 * and of the type arguments given for the type parameters of the classes of the Kotlin members it overrides,
 * see [overriddenKotlinMethods], told by the annotations, or by the Kotlin classes giving them, see [givenNullabilities],
 * like the `Int!` of a `put(@NotNull Integer)` overriding the `put(t: T)` of a Kotlin class given `@Nullable Integer`,
 * so that `put(null)` compiles, though kotlin-reflect, not reading the annotations retained in the class file only,
 * and the annotation of the [method] itself, tell `Int`.
 */
private fun clashingNullabilityPositions(method: Method): Set<Int> {
    val declaringClass = method.declaringClass
    if (declaringClass.isJdkClass || declaringClass.isKotlinClass) return emptySet()
    val parameterTypes = method.parameterTypes
    val references = parameterTypes.indices.filter { !parameterTypes[it].isPrimitive }
    if (references.isEmpty()) return emptySet()
    val overriddenKotlin = overriddenKotlinMethods(method, methodsMatchedByKotlinTypes(method))
    if (overriddenKotlin.isEmpty()) return emptySet()
    val own = javaNullabilities.get(declaringClass).methods[method.name + AsmType.getMethodDescriptor(method)]?.nullability
    val overriddenJava = directlyOverriddenJavaMethods(method).mapNotNull { javaNullabilityOf(it) }
    return references.filterTo(HashSet()) { position ->
        val nullabilities = HashSet<Boolean>()
        own?.types?.get(position)?.let { nullabilities += it }
        overriddenJava.forEach { nullability ->
            (nullability.types[position] ?: false.takeIf { nullability.isMarkedNotNull(position) })?.let { nullabilities += it }
        }
        overriddenKotlin.forEach { inherited ->
            // unless a Kotlin class above joins it with another one, whose joined member the method overrides in its place
            if (takesNullableTypeParameter(inherited, position) && !isJoinedByKotlinClass(declaringClass, inherited, overriddenKotlin)) {
                nullabilities += true
            }
            val type = typeVariableParameterOf(inherited, position, declaringClass, overriddenKotlin)
            val typeClass = type?.genericDeclaration as? Class<*> ?: return@forEach
            nullabilities += givenNullabilities(typeArgumentGivers(declaringClass, typeClass, typeClass.typeParameters.indexOf(type)))
        }
        nullabilities.size > 1
    }
}

/**
 * Whether the method of the Java class [type] of the [name] and the JVM [descriptor], declared by it,
 * takes a platform type as the nullabilities it combines disagree, see [clashingNullabilityPositions],
 * an override of the Kotlin members for K2 then, whose parameter names it takes.
 */
internal fun takesClashingNullability(type: Class<*>, name: String, descriptor: String): Boolean = reflectedValue(default = false) {
    declaredMethodsByDescriptor.get(type)[name + descriptor]?.let { clashingNullabilityPositions(it).isNotEmpty() } == true
}

// the methods declared by a class, but the bridges, by their names and JVM descriptors, read once per class
private val declaredMethodsByDescriptor = object : ClassValue<Map<String, Method>>() {
    override fun computeValue(type: Class<*>): Map<String, Method> = reflectedValue(default = emptyMap()) {
        type.declaredMethods.filter { !it.isBridge }.associateBy { it.name + AsmType.getMethodDescriptor(it) }
    }
}

/**
 * The nullabilities the [givers] of a type argument tell, see [typeArgumentGivers]: `true` of one annotated nullable,
 * `false` of one annotated not null, or marked by `@NullMarked`, none of a platform type, and the one a Kotlin class gives,
 * but only the one of the first path of a Kotlin class joining paths, see [TypeArgumentGiver.join], whose member takes it.
 */
private fun givenNullabilities(givers: List<TypeArgumentGiver>): Set<Boolean> {
    // one per Kotlin class joining paths, of its first one, and every path through no such class,
    // also next to a Kotlin class on a path of its own, like the StrPut of a Java class implementing StrPut and GP<@Nullable String>
    return givers.distinctBy { it.join ?: it }.mapNotNullTo(HashSet()) { giver ->
        when (giver) {
            is TypeArgumentGiver.Java -> if (giver.isNullable) true else false.takeIf { !giver.isPlatform }
            is TypeArgumentGiver.Kotlin -> giver.argument?.isNullable
        }
    }
}

/**
 * The methods of the supertypes of the class of the [method] which kotlin-reflect takes it for an override of,
 * see [platformPositions], matched by their Kotlin types, like the `Object` of an erased type parameter, or the `int` of an `Int`,
 * given `Integer`.
 */
private fun methodsMatchedByKotlinTypes(method: Method): List<Method> {
    val parameterTypes = method.parameterTypes
    return inheritedMethods.get(method.declaringClass)[method.name].orEmpty().filter { inherited ->
        inherited.parameterCount == parameterTypes.size && inherited.parameterTypes.indices.all { position ->
            val type = inherited.parameterTypes[position]
            type.isAssignableFrom(parameterTypes[position]) || type.kotlin.javaObjectType == parameterTypes[position]
        }
    }
}

/**
 * The methods of the Kotlin classes, of the [matched] ones, see [methodsMatchedByKotlinTypes], which the [method] overrides
 * on the JVM, by its JVM descriptors, see [jvmDescriptorsOf], as K2 tells, but the ones a Kotlin subclass declares again,
 * which the [method] does not override, and which hides them from it, like the `put(t: T)` of `GenericPut<Integer>` of `put(Integer)`,
 * declared again as `put(t: Int)` of `IntPut : GenericPut<Int>`,
 * and the ones taking a type parameter of their class, which a Kotlin class gives a primitive type, not nullable,
 * where the [method] takes a boxed type, like the `put(t: T)` of `IntPut : GenericPut<Int>` of `put(Integer)`,
 * through the bridge javac generates, as K2 tells the boxed Java type from the `Int` given for `T`, see [isPrimitiveKotlinTypeArgument],
 * and the ones a Kotlin class above joins with such a one, one member there, taking the primitive type.
 */
private fun overriddenKotlinMethods(method: Method, matched: List<Method>): List<Method> {
    val descriptors = jvmDescriptorsOf(method)
    val (overriding, notOverriding) = matched.filter { it.declaringClass.isKotlinClass }
        .partition { AsmType.getMethodDescriptor(it) in descriptors }
    val parameterTypes = method.parameterTypes
    val givenPrimitive = overriding.filter { inherited ->
        inherited.parameterTypes.indices.any { position ->
            val type = typeVariableParameterOf(inherited, position, method.declaringClass, overriding)
            val typeClass = type?.genericDeclaration as? Class<*>
            val isBoxed = parameterTypes.getOrNull(position)?.let { !it.isPrimitive && it.kotlin.javaPrimitiveType != null } == true
            typeClass != null && isBoxed &&
                isPrimitiveKotlinTypeArgument(method.declaringClass, typeClass, typeClass.typeParameters.indexOf(type))
        }
    }
    // the Kotlin classes above the class of the method, each having one member of the ones it inherits
    val kotlinSupertypes by lazy(LazyThreadSafetyMode.NONE) {
        val supertypes = LinkedHashSet<Class<*>>()
        val pending = ArrayDeque(listOfNotNull(method.declaringClass.superclass) + method.declaringClass.interfaces)
        while (pending.isNotEmpty()) {
            val type = pending.removeFirst()
            if (supertypes.add(type)) pending += listOfNotNull(type.superclass) + type.interfaces
        }
        supertypes.filter { it.isKotlinClass }
    }
    // the member a Kotlin class above joins two of them into, see joinPick, by the nearest such class
    // or the fallback, when more members are joined there
    fun pickOf(first: Method, second: Method, fallback: Method? = null): Method? = kotlinSupertypes.firstOrNull { join ->
        first.declaringClass.isAssignableFrom(join) && second.declaringClass.isAssignableFrom(join)
    }?.let { join -> joinPick(join, first, second, fallback) }
    return overriding.filter { inherited ->
        // a member given a primitive type is overridden only when a Kotlin class joins it with one the method overrides,
        // which the joined member takes the type of, like the put(t: T) of PA<Integer> of `Y : JPA(), GenericPut<Int>`
        (inherited !in givenPrimitive || overriding.any { other -> other !in givenPrimitive && pickOf(inherited, other) == other }) &&
            notOverriding.none { it.declaringClass != inherited.declaringClass && inherited.declaringClass.isAssignableFrom(it.declaringClass) } &&
            // nor the ones a Kotlin class joins with one given a primitive type, one member taking it there,
            // like the put(t: T) of GenericPut<@NotNull Integer> joined with the one of GenericDefaultPut<Int>
            givenPrimitive.none { primitive ->
                primitive.declaringClass != inherited.declaringClass && pickOf(primitive, inherited, fallback = primitive) == primitive
            }
    }
}

/**
 * The one of the methods [first] and [second], of supertypes of the Kotlin class [join], which the member K2 joins them into
 * there takes the types of: the one of the more specific return type, or else the one reached first,
 * depth-first in the order of the declarations of the supertypes, see [kotlinSuperclassPositions],
 * like the put(t: T) of the `PA<Integer>` of a Java superclass of `abstract class Y : JPA(), GenericPut<Int>`, taking `Int!`,
 * which a Java `put(Integer)` below overrides then, unlike the one of `abstract class Y : GenericPut<Int>, JPA()`, taking `Int`.
 */
internal fun joinPick(join: Class<*>, first: Method, second: Method, fallback: Method? = null): Method? {
    // told only of a join of these two, as K2 groups more of them around the first one, which might keep them apart,
    // like the put(t: T) of GenericTypedReturnPut<Int, String> next to the put(t: T) of GenericPut<@Nullable Integer> declared first,
    // and the one of a Java superclass given Integer, which joins the latter
    if (!isPlainJoin(join, first.name, first.parameterCount)) return fallback
    // the return types as the join sees them, like the String of the put(t: T): R of GenericTypedReturnPut<Int, String>,
    // erased to Object on the JVM, or the erased ones, when not told
    // a primitive type and its boxed type alike, like the int of put(t: Int): Int and the Integer of R given Integer
    val (firstReturn, isFirstPlatform) = returnTypeSeenBy(join, first).let { (type, isPlatform) -> type.kotlin.javaObjectType to isPlatform }
    val (secondReturn, isSecondPlatform) = returnTypeSeenBy(join, second).let { (type, isPlatform) -> type.kotlin.javaObjectType to isPlatform }
    // a platform type less specific than the same type without it, like the String! a Java class gives for R
    if (firstReturn == secondReturn && isFirstPlatform != isSecondPlatform) return if (isFirstPlatform) second else first
    if (firstReturn != secondReturn) {
        if (secondReturn.isAssignableFrom(firstReturn)) return first
        if (firstReturn.isAssignableFrom(secondReturn)) return second
    }
    val visited = HashSet<Class<*>>()
    fun reached(type: Class<*>): Method? {
        if (!visited.add(type)) return null
        if (type == first.declaringClass) return first
        if (type == second.declaringClass) return second
        val position = kotlinSuperclassPositions.get(type)
        val interfaces = type.interfaces.toList()
        val supertypes = type.superclass?.let { interfaces.take(position) + it + interfaces.drop(position) } ?: interfaces
        return supertypes.firstNotNullOfOrNull { supertype ->
            supertype.takeIf { first.declaringClass.isAssignableFrom(it) || second.declaringClass.isAssignableFrom(it) }?.let(::reached)
        }
    }
    return reached(join) ?: first
}

/**
 * Whether K2 joins the members of the [name] and the [parameterCount] the Kotlin class [join] inherits along its paths
 * into one, which [joinPick] tells: two of them, or more, when the first one reached, depth-first in the order of declaration,
 * takes a platform type a Java class gives, which any of them joins, and its class is reached once,
 * but none when one of them is deprecated as hidden, which the compiler may group with some of them first (#384),
 * or when the walk exceeds its budget of supertypes.
 * A member is the one of a Kotlin class, also deprecated as hidden, or of a Java class, but an interface,
 * reached first along each path, the JDK classes not walked.
 */
private fun isPlainJoin(join: Class<*>, name: String, parameterCount: Int): Boolean {
    // the classes declaring them, by each path, and whether the first one takes a platform type
    val reached = ArrayList<Class<*>>()
    var isFirstPlatform = false
    var isHiddenJoined = false
    // every path is walked, a budget keeping a lattice of supertypes from taking exponential time, more of them told apart anyway
    var budget = 4096
    fun walk(type: Class<*>, giver: Class<*>?, depth: Int) {
        if (depth > 64 || --budget < 0 || type.isJdkClass) return
        val declared = if (!type.isKotlinClass && type.isInterface) null else reflectedValue(default = null) {
            type.declaredMethods.firstOrNull { it.name == name && it.parameterCount == parameterCount && !it.isBridge && !Modifier.isStatic(it.modifiers) }
        }
        if (declared != null && type != join) {
            if (declared.isSynthetic) isHiddenJoined = true
            if (reached.isEmpty()) {
                isFirstPlatform = !type.isKotlinClass || giver != null && !giver.isKotlinClass &&
                    type.typeParameters.indices.all { givesPlatformTypeArguments(giver, type, it) }
            }
            reached += type
            return
        }
        val position = kotlinSuperclassPositions.get(type)
        reflectedValue(default = emptyList()) {
            val interfaces = type.interfaces.toList()
            type.superclass?.let { interfaces.take(position) + it + interfaces.drop(position) } ?: interfaces
        }.forEach { walk(it, type, depth + 1) }
    }
    walk(join, null, 0)
    // nor of a hidden one, which the compiler may group with some of them first
    if (budget < 0 || isHiddenJoined) return false
    // but not when the class of the first one is reached again, given other type arguments by Kotlin, a member apart then,
    // like the put(t: T) of GenericCharSequencePut<Int> next to the one a Java class gives Integer
    return reached.size <= 2 || isFirstPlatform && reached.count { it == reached.first() } == 1
}

/**
 * The class of the return type of the [method], of a supertype of the [join], with the type arguments the [join] gives
 * its type parameters substituted, like `String` of the `put(t: T): R` of `GenericTypedReturnPut<Int, String>`,
 * along the first path to its class, or its erased return type, when it cannot be told,
 * and whether a Java class gives it along every path, a platform type then,
 * like the `String!` of a Java `JR extends GenericTypedReturnPut<Integer, String>`.
 */
private fun returnTypeSeenBy(join: Class<*>, method: Method): Pair<Class<*>, Boolean> = reflectedValue(default = method.returnType to false) {
    var type: Type = method.genericReturnType
    var isPlatform = false
    val visited = HashSet<Class<*>>()
    // the type arguments of the supertypes of the classes walked from the join, by their type variables,
    // and whether a Java class gives them, a platform type then, unless annotated, see givesPlatformTypeArguments
    val given = HashMap<TypeVariable<*>, Pair<Type, Boolean>>()
    fun walk(current: Class<*>) {
        if (!visited.add(current)) return
        (listOfNotNull(current.genericSuperclass) + current.genericInterfaces).forEach { supertype ->
            val raw = ((supertype as? ParameterizedType)?.rawType ?: supertype) as? Class<*> ?: return@forEach
            if (!method.declaringClass.isAssignableFrom(raw)) return@forEach
            (supertype as? ParameterizedType)?.actualTypeArguments?.forEachIndexed { index, argument ->
                raw.typeParameters.getOrNull(index)?.let { variable ->
                    val isJavaGiven = !current.isKotlinClass && givesPlatformTypeArguments(current, raw, index)
                    // a platform type only when given by Java along every path, like Integer by a Java class and Int by Kotlin
                    given[variable] = given[variable]?.let { (first, isPlatform) -> first to (isPlatform && isJavaGiven) }
                        ?: (argument to isJavaGiven)
                }
            }
            walk(raw)
        }
    }
    walk(join)
    repeat(visited.size + 1) {
        val variable = type as? TypeVariable<*> ?: return@repeat
        val (argument, isJavaGiven) = given[variable] ?: return@repeat
        type = argument
        isPlatform = isPlatform || isJavaGiven
    }
    when (val resolved = type) {
        is Class<*> -> resolved to isPlatform
        is ParameterizedType -> (resolved.rawType as? Class<*> ?: method.returnType) to isPlatform
        else -> method.returnType to false
    }
}

/**
 * Whether kotlin-reflect takes the return type of the [method], of a class not of the JDK, from the member of a Kotlin supertype
 * which the [method] does not override on the JVM, see [overriddenKotlinMethods], like the `String` of the `put(key: Int): String`
 * of a Kotlin interface for the `String put(Integer)` of a Java class implementing it by `put(int)`,
 * which K2 sees as a method of its own, returning the platform type `String!`, see [returnsPlatformType].
 */
private fun isReturnTypeOfKotlinMemberNotOverridden(method: Method): Boolean {
    if (method.declaringClass.isJdkClass) return false
    val matched = methodsMatchedByKotlinTypes(method)
    return matched.any { it.declaringClass.isKotlinClass } && overriddenKotlinMethods(method, matched).isEmpty()
}

// whether this class is a Kotlin one, compiled with its metadata
private val Class<*>.isKotlinClass: Boolean get() = isAnnotationPresent(Metadata::class.java)

/**
 * Whether a Java class gives the type argument of the type parameter at the [index] of the [typeClass],
 * a supertype of the [javaClass], as seen by it, a platform type then, like the `Integer` of `GenericPut<Integer>`,
 * or the `T` of `GenericPut<T>` of its own type parameter, maybe of a Kotlin class between them, like `Mid<Integer>` of `Mid<T> : GenericPut<T>`,
 * unlike a Kotlin class, like the `Int` of `IntPut : GenericPut<Int>`, which a Java class implements in turn,
 * or a raw Java supertype, also a platform type, along the first path to the [typeClass], depth-first, see [typeArgumentGivers],
 * unless the Java class gives it as no platform type, like annotated, see [TypeArgumentGiver.Java.isPlatform],
 * or a Kotlin class gives a type which is not nullable along another path, like the `Int` of `IntPut`
 * for a Java class implementing `GenericPut<Integer>` first, through a Java interface, and `IntPut`,
 * whose `put(Integer)` K2 enhances by both, taking `Int`, so that `put(null)` does not compile.
 */
private fun isJavaTypeArgument(javaClass: Class<*>, typeClass: Class<*>, index: Int): Boolean {
    val givers = typeArgumentGivers(javaClass, typeClass, index)
    val first = givers.firstOrNull() as? TypeArgumentGiver.Java ?: return false
    // one annotated nullable along any path makes it accept null, also next to one annotated not null, which disagree
    val acceptsNull = first.isPlatform || givers.any { it is TypeArgumentGiver.Java && it.isNullable }
    // but one given by a Kotlin class joined with the first path by a Kotlin class above the Java one,
    // whose member takes the type arguments of its first path, like the Integer of a Java superclass of
    // `abstract class Y : JavaBase(), GenericPut<Int>` for the put(Integer) of a Java subclass of it, so that put(null) compiles
    return acceptsNull && givers.none { giver ->
        giver is TypeArgumentGiver.Kotlin && giver.argument?.isNullable == false && (first.join == null || giver.join != first.join)
    }
}

/**
 * Whether a Kotlin class gives a primitive type, not nullable, as the type argument of the type parameter at the [index]
 * of the [typeClass], a supertype of the [javaClass], as seen by it, like the `Int` of `IntPut : GenericPut<Int>`,
 * as its Kotlin metadata tells, unlike the `Integer` of the generic signature of its JVM class, telling no nullability,
 * along the first path to the [typeClass], see [typeArgumentGivers], which K2 tells the override by, see [isJavaTypeArgument].
 */
private fun isPrimitiveKotlinTypeArgument(javaClass: Class<*>, typeClass: Class<*>, index: Int): Boolean {
    val giver = typeArgumentGivers(javaClass, typeClass, index).firstOrNull() as? TypeArgumentGiver.Kotlin ?: return false
    return giver.argument?.let { !it.isNullable && it.isPrimitive } == true
}

/**
 * The class giving the type argument of the type parameter of a supertype, see [typeArgumentGivers].
 */
private sealed interface TypeArgumentGiver {

    // a Java class, giving a platform type, or a raw Java supertype, or one annotated nullable, accepting null alike,
    // see givesNullableTypeArgument, or giving it as read, not nullable, see givesPlatformTypeArguments
    class Java(val isPlatform: Boolean, val isNullable: Boolean = false, override val join: Class<*>? = null) : TypeArgumentGiver

    // a Kotlin class naming the type class as its direct supertype, giving the argument, if told, see kotlinTypeArguments
    class Kotlin(val argument: KotlinTypeArgument?, override val join: Class<*>? = null) : TypeArgumentGiver

    // the first Kotlin class of the path to the giver, above the Java class asking, which has one member of the ones
    // of all its paths, of the type arguments of the first one, see isJavaTypeArgument, or null of a path of Java classes
    val join: Class<*>?

}

/**
 * A type argument a Kotlin class gives to its direct supertype, as its Kotlin metadata tells, see [kotlinTypeArguments].
 */
private class KotlinTypeArgument(val isNullable: Boolean, val isPrimitive: Boolean)

/**
 * The type arguments which are classes, see [KotlinTypeArgument], a Kotlin class gives to its direct supertypes,
 * and its own type parameters it passes on as nullable, like the `T?` of `KQ<T> : JMid<T?>`, by their indices, by the JVM names of the supertypes, read once per class, see [typeArgumentGivers],
 * none of a class whose metadata cannot be read.
 */
private val kotlinTypeArguments = object : ClassValue<Map<String, Map<Int, KotlinTypeArgument>>>() {
    override fun computeValue(type: Class<*>): Map<String, Map<Int, KotlinTypeArgument>> = reflectedValue(default = emptyMap()) {
        val supertypes = readKmClass(type)?.supertypes.orEmpty()
        // the supertypes of the metadata by the ones of the JVM class, by the names their own metadata tells,
        // or of a Java class, by its binary name, like the `JMid<Int?>` of `interface KN : JMid<Int?>`
        (listOfNotNull(type.superclass) + type.interfaces).associate { supertypeClass ->
            val name = readKmClass(supertypeClass)?.name ?: supertypeClass.name.replace('.', '/').replace('$', '.')
            val supertype = supertypes.firstOrNull { (it.classifier as? KmClassifier.Class)?.name == name }
            supertypeClass.name to supertype?.arguments.orEmpty().withIndex().mapNotNull { (index, argument) ->
                val argumentType = argument.type
                when (val classifier = argumentType?.classifier) {
                    is KmClassifier.Class -> index to KotlinTypeArgument(argumentType.isNullable, classifier.name in PRIMITIVE_CLASS_NAMES)
                    // a type parameter of its own passed on as nullable, like the `T?` of `interface KQ<T> : JMid<T?>`
                    is KmClassifier.TypeParameter -> (index to KotlinTypeArgument(isNullable = true, isPrimitive = false))
                        .takeIf { argumentType.isNullable }
                    else -> null
                }
            }.toMap()
        }
    }
}

/**
 * The number of the interfaces a Kotlin class names before its superclass, like `1` of `abstract class Mid : IntPut, Base()`,
 * as its Kotlin metadata tells, read once per class, while its JVM class tells the superclass apart from the interfaces,
 * or `0` of a Java class, or when not told, like of a superclass the metadata does not name, see [typeArgumentGivers].
 */
private val kotlinSuperclassPositions = object : ClassValue<Int>() {
    override fun computeValue(type: Class<*>): Int = reflectedValue(default = 0) {
        val superclass = type.superclass?.takeIf { type.isKotlinClass && it != Any::class.java } ?: return@reflectedValue 0
        val name = readKmClass(superclass)?.name ?: kotlinClassName(superclass)
        val position = readKmClass(type)?.supertypes.orEmpty().indexOfFirst { (it.classifier as? KmClassifier.Class)?.name == name }
        position.coerceIn(0, type.interfaces.size)
    }
}

/**
 * The classes giving the type argument of the type parameter at the [index] of the [typeClass], a supertype of the [javaClass],
 * as seen by it, through the type parameters of the classes between them, see [isJavaTypeArgument], each naming the [typeClass]
 * as its direct supertype, depth-first in the order of declaration of the supertypes, as K2 walks them: of a Java class
 * the superclass first, of a Kotlin class as its metadata names them, see [kotlinSuperclassPositions],
 * the first one telling what K2 takes a method of the [javaClass] for an override of, see [isPrimitiveKotlinTypeArgument],
 * like the Java `Base implements GenericPut<Integer>` of `class X extends Base implements IntPut`, or none if not found.
 * The supertypes of a class whose generic signature cannot be read are taken raw.
 */
private fun typeArgumentGivers(
    javaClass: Class<*>,
    typeClass: Class<*>,
    index: Int,
    resolved: MutableMap<Pair<Class<*>, Int>, List<TypeArgumentGiver>> = HashMap()
): List<TypeArgumentGiver> {
    resolved[typeClass to index]?.let { return it }
    // a type parameter given in terms of itself is never met, but must not recurse
    resolved[typeClass to index] = emptyList()
    val givers = ArrayList<TypeArgumentGiver>()
    val visited = HashSet<Class<*>>()
    fun walk(type: Class<*>, above: Class<*>?) {
        if (!visited.add(type)) return
        val join = above ?: type.takeIf { it != javaClass && it.isKotlinClass }
        val superclassPosition = kotlinSuperclassPositions.get(type)
        fun <T> ordered(superclass: T?, interfaces: List<T>): List<T> =
            if (superclass == null) interfaces else interfaces.take(superclassPosition) + superclass + interfaces.drop(superclassPosition)
        val supertypes: List<Type> = reflectedValue(default = null) { ordered(type.genericSuperclass, type.genericInterfaces.toList()) }
            ?: reflectedValue(default = emptyList()) { ordered<Type>(type.superclass, type.interfaces.toList()) }
        supertypes.forEach { supertype ->
            val supertypeClass = (supertype as? ParameterizedType)?.rawType as? Class<*> ?: supertype as? Class<*> ?: return@forEach
            when {
                supertypeClass != typeClass -> walk(supertypeClass, join)
                supertype !is ParameterizedType -> givers += TypeArgumentGiver.Java(isPlatform = true, join = join)
                !type.isKotlinClass -> givesNullableTypeArgument(type, typeClass, index).let { isNullable ->
                    val isPlatform = isNullable || givesPlatformTypeArguments(type, typeClass, index)
                    // a type variable of its own passed on, not annotated, like the T of `JMid<T> extends GenericPut<T>`,
                    // as a platform type, or as given, by a class marked by @NullMarked, which a type argument annotated nullable,
                    // or a nullable one of a Kotlin class, given for it makes nullable, like `JMid<@Nullable Integer>`,
                    // while any other one stays as it is there
                    val supertypeIndex = if (type.superclass == typeClass) -1 else type.interfaces.indexOf(typeClass)
                    val isAnnotated = javaNullabilities.get(type).supertypeArguments[supertypeIndex]?.containsKey("$index;") == true
                    val passed = (supertype.actualTypeArguments.getOrNull(index) as? TypeVariable<*>)?.takeIf { !isAnnotated }
                    val owner = passed?.genericDeclaration as? Class<*>
                    val isPassedNullable = owner != null && typeArgumentGivers(javaClass, owner, owner.typeParameters.indexOf(passed), resolved)
                        .any { (it is TypeArgumentGiver.Java && it.isNullable) || (it is TypeArgumentGiver.Kotlin && it.argument?.isNullable == true) }
                    givers += TypeArgumentGiver.Java(isPlatform || isPassedNullable, isNullable || isPassedNullable, join)
                }
                else -> when (val argument = supertype.actualTypeArguments.getOrNull(index)) {
                    // a type parameter passed on as nullable gives a nullable type, whatever it is given in turn
                    is TypeVariable<*> -> kotlinTypeArguments.get(type)[typeClass.name]?.get(index)?.let { nullable ->
                        givers += TypeArgumentGiver.Kotlin(nullable, join)
                    } ?: (argument.genericDeclaration as? Class<*>)?.let { argumentClass ->
                        givers += typeArgumentGivers(javaClass, argumentClass, argumentClass.typeParameters.indexOf(argument), resolved)
                    }
                    else -> givers += TypeArgumentGiver.Kotlin(kotlinTypeArguments.get(type)[typeClass.name]?.get(index), join)
                }
            }
        }
    }
    walk(javaClass, above = null)
    resolved[typeClass to index] = givers
    return givers
}

/**
 * The instance methods of the supertypes of a class, but the private ones, and the bridges, by their names,
 * also the synthetic ones of the members of a Kotlin interface deprecated as hidden, computed once per class,
 * a method of a class might be taken for an override of, see [platformPositions],
 * the ones of the supertypes which cannot be reflected left out, like on a broken classpath.
 */
private val inheritedMethods = object : ClassValue<Map<String, List<Method>>>() {
    override fun computeValue(type: Class<*>): Map<String, List<Method>> {
        val methods = HashMap<String, MutableList<Method>>()
        val visited = HashSet<Class<*>>()
        val pending = ArrayDeque<Class<*>>()
        fun Class<*>.enqueueSupertypes() = reflectedValue(default = Unit) {
            superclass?.let { pending += it }
            pending += interfaces
        }
        type.enqueueSupertypes()
        while (pending.isNotEmpty()) {
            val supertype = pending.removeFirst()
            if (!visited.add(supertype)) continue
            reflectedValue(default = Unit) {
                supertype.declaredMethods.forEach { method ->
                    if (!Modifier.isStatic(method.modifiers) && !Modifier.isPrivate(method.modifiers) && !method.isBridge) {
                        methods.getOrPut(method.name) { ArrayList() } += method
                    }
                }
            }
            supertype.enqueueSupertypes()
        }
        return methods
    }
}

/**
 * The types of the JDK methods which K2 enhances as definitely not nullable, like `V & Any`,
 * by the JVM signatures of the methods, like `java/util/Map.merge(…)`,
 * and the positions of their value parameters, like `1` of the value of `merge`,
 * by the positions of the types in each one, the type itself first, then its type arguments, in depth-first order,
 * like `1` and `2` of the `V` and `V` of `BiFunction<V, V, V>`:
 * the definitely not nullable ones of `PREDEFINED_FUNCTION_ENHANCEMENT_INFO_BY_SIGNATURE` of the compiler,
 * but the ones of `java.util.Optional`, a final class, whose members are never inherited,
 * compared with the copy of kotlin-reflect by `ReflectedDeclarationsTest`,
 * which also guards that they are only the value parameters of the methods of `java.util.Map`,
 * the only ones [enhanceDefinitelyNotNull] applies.
 * kotlin-reflect applies them too, though its public API does not tell such a type apart from a type parameter
 * of a Java method overriding a mapped member, like `E` of `add` of `java.util.TreeSet`, which is not enhanced so.
 */
internal val DEFINITELY_NOT_NULL_JDK_TYPES: Map<String, Map<Int, Set<Int>>> = mapOf(
    "java/util/Map.computeIfPresent(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;" to
        mapOf(1 to setOf(2)),
    "java/util/Map.merge(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;" to
        mapOf(1 to setOf(0), 2 to setOf(1, 2))
)

// telling most functions apart without resolving their JVM methods
private val definitelyNotNullJdkMethodNames: Set<String> =
    DEFINITELY_NOT_NULL_JDK_TYPES.keys.mapTo(HashSet()) { it.substringAfter('.').substringBefore('(') }

/**
 * A [method] of `java.util.Map` of the [DEFINITELY_NOT_NULL_JDK_TYPES], with its [genericParameterTypes],
 * and its [enhanced] types, by the positions of its value parameters.
 */
private class EnhancedMapMethod(val method: Method, val genericParameterTypes: List<Type>, val enhanced: Map<Int, Set<Int>>)

/**
 * The methods of `java.util.Map` of the [DEFINITELY_NOT_NULL_JDK_TYPES], read once.
 */
private val definitelyNotNullMapMethods: List<EnhancedMapMethod> by lazy {
    val mapClass = Map::class.java
    mapClass.methods.mapNotNull { method ->
        val signature = AsmType.getInternalName(mapClass) + "." + method.name + AsmType.getMethodDescriptor(method)
        DEFINITELY_NOT_NULL_JDK_TYPES[signature]?.let { EnhancedMapMethod(method, method.genericParameterTypes.toList(), it) }
    }
}

/**
 * Marks the types of the value parameters of the [function], converted from this one,
 * which K2 enhances as definitely not nullable, see [DEFINITELY_NOT_NULL_JDK_TYPES],
 * also of a method overriding the JDK one, like `merge` of `java.util.HashMap`, which inherits the enhancement,
 * even with narrower parameter types, see [overriddenMapMethod],
 * when they are type parameters, like the `V` of the value of `merge`, unlike a type argument given by a subclass,
 * like the `List<T>` of a Java `ListValueMap<T> extends HashMap<String, List<T>>`, whose `T` is not enhanced,
 * the types of the override told by the ones of the `java.util.Map` method they stand for, see [alignedTypes].
 * Whether such a type is rendered as definitely not nullable, like `V & Any`, is decided by the bounds of its type parameter,
 * see [notNullableTypeParameters], as the one substituted for it might be not nullable, like the `V` of a `V : Any`.
 */
private fun KFunction<*>.enhanceDefinitelyNotNull(function: KmFunction) {
    if (name !in definitelyNotNullJdkMethodNames) return
    enhanceDefinitelyNotNull(reflectedValue(default = null) { javaMethod } ?: return, function)
}

/**
 * Marks the types of the value parameters of the [function], converted from the [method], see [KFunction.enhanceDefinitelyNotNull].
 */
private fun enhanceDefinitelyNotNull(method: Method, function: KmFunction) {
    if (method.name !in definitelyNotNullJdkMethodNames) return
    val overridden = reflectedValue(default = null) { overriddenMapMethod(method) } ?: return
    overridden.enhanced.forEach { (position, indices) ->
        val mapType = overridden.genericParameterTypes.getOrNull(position) ?: return@forEach
        val types = alignedTypes(mapType, function.valueParameters.getOrNull(position)?.type)
        indices.mapNotNull { types.getOrNull(it) }.filter { it.classifier is KmClassifier.TypeParameter }.forEach { type ->
            type.isNullable = false
            type.isDefinitelyNonNull = true
        }
    }
}

/**
 * The method of `java.util.Map` of the [DEFINITELY_NOT_NULL_JDK_TYPES], see [EnhancedMapMethod], which the [method] declares or overrides,
 * or `null` if none.
 * An override might take narrower parameter types, like `merge(String, V, BiFunction)`
 * of a Java `StringKeyMap<V> extends HashMap<String, V>`, of a JVM signature of its own,
 * which overrides by the Java rule: its parameter types are the erasures of the ones of the `java.util.Map` method,
 * of the type arguments of `java.util.Map` given by the class declaring the [method], see [supertypeErasures].
 */
private fun overriddenMapMethod(method: Method): EnhancedMapMethod? {
    val candidates = definitelyNotNullMapMethods.filter {
        it.method.name == method.name && it.genericParameterTypes.size == method.parameterCount
    }
    if (candidates.isEmpty()) return null
    val erasures = mapErasures.get(method.declaringClass) ?: return null
    val parameterTypes = method.parameterTypes.toList()
    return candidates.firstOrNull { candidate -> candidate.genericParameterTypes.map { erasure(it, erasures) } == parameterTypes }
}

/**
 * The erasures of the type arguments of `java.util.Map`, see [supertypeErasures], by the classes implementing it,
 * computed once per class, like for each of its methods enhanced.
 */
private val mapErasures = object : ClassValue<Map<TypeVariable<*>, Class<*>>?>() {
    override fun computeValue(type: Class<*>): Map<TypeVariable<*>, Class<*>>? =
        reflectedValue(default = null) { supertypeErasures(type, Map::class.java) }
}

/**
 * The types of the value parameter of a method overriding a method of `java.util.Map`, the [type],
 * standing for the ones of the parameter of the `java.util.Map` method, the [mapType], in depth-first order,
 * the type itself first, then its type arguments, see [DEFINITELY_NOT_NULL_JDK_TYPES],
 * where a type variable of `java.util.Map`, like `V`, stands for the whole type given for it,
 * like `List<T>`, of whose type arguments none stands for a type of the [mapType],
 * and `null` stands for a type the [type] does not tell, like the type argument of a raw type, or a star projection.
 */
private fun alignedTypes(mapType: Type, type: KmType?): List<KmType?> = buildList {
    fun visit(mapType: Type, type: KmType?) {
        add(type)
        if (mapType !is ParameterizedType) return
        mapType.actualTypeArguments.forEachIndexed { index, argument ->
            // a wildcard, like `? super V`, is a projection of its bound, like `in V`
            val bound = (argument as? WildcardType)?.let { it.lowerBounds.firstOrNull() ?: it.upperBounds.firstOrNull() } ?: argument
            visit(bound, type?.arguments?.getOrNull(index)?.type)
        }
    }
    visit(mapType, type)
}

/**
 * The erasures of the type arguments of the type variables of the [target] class, a supertype of the [javaClass],
 * where the type variables of the [javaClass] are the erasures of their bounds,
 * like `String` and `Object` of `K` and `V` of `java.util.Map` seen from a `StringKeyMap<V> extends HashMap<String, V>`,
 * or `null` if the [target] is not a supertype of the [javaClass].
 * It does not reuse the Java erasure of the [OverrideResolver], whose `javaSubstitution` resolves the types,
 * by their Kotlin names, of the members of an owner class it reads, while this compares the JVM classes of a reflected method.
 */
private fun supertypeErasures(
    javaClass: Class<*>,
    target: Class<*>,
    erasures: Map<TypeVariable<*>, Class<*>> = javaClass.typeParameters.associateWith { erasure(it, emptyMap()) }
): Map<TypeVariable<*>, Class<*>>? {
    if (javaClass == target) return erasures
    if (!target.isAssignableFrom(javaClass)) return null
    return (listOfNotNull(javaClass.genericSuperclass) + javaClass.genericInterfaces).firstNotNullOfOrNull { supertype ->
        val rawType = (if (supertype is ParameterizedType) supertype.rawType else supertype) as? Class<*>
            ?: return@firstNotNullOfOrNull null
        // a raw supertype gives the erasures of the bounds of its type variables
        val arguments = (supertype as? ParameterizedType)?.actualTypeArguments
        supertypeErasures(rawType, target, rawType.typeParameters.withIndex().associate { (index, typeVariable) ->
            typeVariable to erasure(arguments?.getOrNull(index) ?: typeVariable, erasures)
        })
    }
}

/**
 * The erasure of the Java [type], where the type variables of the [erasures] are erased to them,
 * and any other one to the erasure of its first bound.
 */
private fun erasure(type: Type, erasures: Map<TypeVariable<*>, Class<*>>): Class<*> {
    var erased: Type = type
    // javac rejects cyclic bounds, but a malformed class file might declare them, which reflection does not check
    val visited = mutableSetOf<TypeVariable<*>>()
    while (erased is TypeVariable<*> && visited.add(erased)) {
        erased = erasures[erased] ?: erased.bounds.firstOrNull() ?: Any::class.java
    }
    return when (erased) {
        is Class<*> -> erased
        is ParameterizedType -> erased.rawType as Class<*>
        is GenericArrayType -> JavaArray.newInstance(erasure(erased.genericComponentType, erasures), 0).javaClass
        is WildcardType -> erasure(erased.upperBounds.firstOrNull() ?: Any::class.java, erasures)
        else -> Any::class.java
    }
}

/**
 * The declaration of this property in the Kotlin metadata, like for a function, see [toKmFunction].
 * A property with context parameters, or an extension receiver, is listed by kotlin-reflect among the members,
 * but not among the member properties, thus never a property of a built-in type, see [toKmBuiltinClass].
 */
@OptIn(ExperimentalContextParameters::class)
internal fun KProperty<*>.toKmProperty(typeParameters: ReflectedTypeParameters): KmProperty {
    val scope = typeParameters.withOwn(this.typeParameters)
    val property = KmProperty(name)
    property.visibility = reflectedVisibility(visibility)
    property.modality = reflectedModality(this)
    property.typeParameters += this.typeParameters.map { it.toKmTypeParameter(scope) }
    parameters.contextParametersTo(property.contextParameters, scope)
    property.receiverParameterType = parameters.extensionReceiverType(scope)
    if (this is KMutableProperty<*>) {
        property.isVar = true
        property.setter = KmPropertyAccessorAttributes().also { it.visibility = reflectedVisibility(setter.visibility) }
    }
    property.returnType = returnType.toKmType(scope)
    return property
}

/**
 * Adds the context parameters among these parameters of a callable to the [contextParameters] of its declaration,
 * an anonymous one named `_`, like in the Kotlin metadata.
 */
@OptIn(ExperimentalContextParameters::class)
private fun List<KParameter>.contextParametersTo(contextParameters: MutableList<KmValueParameter>, scope: ReflectedTypeParameters) {
    filter { it.kind == KParameter.Kind.CONTEXT }.mapTo(contextParameters) {
        KmValueParameter(it.name ?: "_").apply { type = it.type.toKmType(scope) }
    }
}

/**
 * The type of the extension receiver among these parameters of a callable, or `null` if it is not an extension.
 */
private fun List<KParameter>.extensionReceiverType(scope: ReflectedTypeParameters): KmType? =
    firstOrNull { it.kind == KParameter.Kind.EXTENSION_RECEIVER }?.type?.toKmType(scope)

/**
 * This modality of a member described by kotlin-reflect, declared in the [kmClass], where an open member of a final class
 * is final, like a method of a final Java class, which Java does not have to declare final,
 * like `describeConstable()` of `java.lang.String`.
 */
internal fun Modality.finalIn(kmClass: KmClass): Modality =
    if (kmClass.modality == Modality.FINAL && this == Modality.OPEN) Modality.FINAL else this

private fun reflectedVisibility(visibility: KVisibility?): Visibility = when (visibility) {
    KVisibility.PUBLIC -> Visibility.PUBLIC
    KVisibility.PROTECTED -> Visibility.PROTECTED
    KVisibility.INTERNAL -> Visibility.INTERNAL
    KVisibility.PRIVATE -> Visibility.PRIVATE
    null -> Visibility.LOCAL
}

private fun reflectedModality(callable: KCallable<*>): Modality = when {
    callable.isAbstract -> Modality.ABSTRACT
    callable.isOpen -> Modality.OPEN
    else -> Modality.FINAL
}

private fun KTypeParameter.toKmTypeParameter(scope: ReflectedTypeParameters): KmTypeParameter =
    KmTypeParameter(name, scope.idOf(this), variance.toKmVariance()).also { typeParameter ->
        typeParameter.isReified = isReified
        // like the implicit Any! bound of a Java type parameter, which admits nullable type arguments
        upperBounds.mapTo(typeParameter.upperBounds) { it.toKmType(scope, platformAsNullable = true) }
    }

/**
 * The `clone()` of the array type [kmClass], like `fun clone(): IntArray`, or `fun clone(): Array<T>`,
 * a member the compiler adds to the array types on the JVM, overriding the protected `clone()` of `kotlin.Cloneable`,
 * which kotlin-reflect 2.5 describes as the protected `clone(): Any` of `java.lang.Object` instead,
 * or `null` if the [kmClass] is no array type.
 */
internal fun arrayCloneFunction(kmClass: KmClass): KmFunction? {
    if (kmClass.name != ARRAY_CLASS.name && kmClass.name !in primitiveArrayElementTypes) return null
    return KmFunction("clone").also { function ->
        function.visibility = Visibility.PUBLIC
        function.modality = Modality.FINAL
        function.returnType = classType(kmClass.name).also { type ->
            kmClass.typeParameters.mapTo(type.arguments) { KmTypeProjection(KmVariance.INVARIANT, typeParameterType(it.id)) }
        }
    }
}

/**
 * The element types of the arrays of primitive and unsigned values, like `IntArray`, typing a vararg parameter.
 */
private val primitiveArrayElementTypes: Map<String, String> = listOf(
    "Boolean", "Char", "Byte", "Short", "Int", "Long", "Float", "Double", "UByte", "UShort", "UInt", "ULong"
).associate { "kotlin/${it}Array" to "kotlin/$it" }

/**
 * The element type of a vararg parameter typed as the [arrayType], like `T` of `Array<out T>`, or `Int` of `IntArray`,
 * or else the [arrayType] itself, not to fail the whole class, should a future standard library declare another array type.
 */
internal fun varargElementType(arrayType: KmType): KmType =
    arrayType.arguments.singleOrNull()?.type
        ?: primitiveArrayElementTypes[(arrayType.classifier as? KmClassifier.Class)?.name]?.let { classType(it) }
        ?: arrayType

/**
 * The declaration of this parameter in the Kotlin metadata, at the [position] among the value parameters,
 * of a callable declaring the [ownTypeParameters], whose type arguments are inferred at the call,
 * unlike the ones of the class, given by the receiver, and whether its type, if a type parameter of the class,
 * is not nullable, unlike a platform type, see [isNotNullClassTypeParameter], told only when needed,
 * like the names of the own type parameters taken as given, the [givenTypeVariables], see [givenTypeVariableNames].
 */
private fun KParameter.toKmValueParameter(
    position: Int,
    scope: ReflectedTypeParameters,
    ownTypeParameters: List<KTypeParameter>,
    isNotNullClassTypeParameter: Lazy<Boolean>,
    givenTypeVariables: Lazy<Set<String>>
): KmValueParameter =
    KmValueParameter(name ?: "arg$position").also { parameter ->
        // a Java parameter of a platform type, like Any! of Object, accepts null,
        // but a vararg one, whose array is never null, and which tells the nullability of its elements below,
        // and one of a type parameter of the class of a JDK member K2 enhances, like E! of `addFirst` of `java.util.List`,
        // which accepts null only when the type argument of the receiver does, unlike for `addFirst(null)` of a `MutableList<String>`,
        // see isNotNullClassTypeParameter, while K2 takes the one of a member of another Java class as a platform type,
        // like `addFirst(null)` of a Java subclass of `java.util.ArrayList<String>` overriding it, which compiles
        val classifier = type.classifier
        val isClassTypeParameter = classifier is KTypeParameter && classifier !in ownTypeParameters &&
            isNotNullClassTypeParameter.value
        // or of a type parameter of the Java method itself, which the compiler takes as given, like the U of
        // `<U extends @NonNull Object> void id(U value)`, so that `id<String>(null)` does not compile
        fun KType.isGivenTypeVariable(): Boolean = (this.classifier as? KTypeParameter)
            ?.let { it in ownTypeParameters && it.name in givenTypeVariables.value } == true
        // the platform types nested in it, marked to be rendered as the widest type kotlinc accepts, see widenedParameterType
        val isPlatformMarked: (KType) -> Boolean = { !it.isGivenTypeVariable() }
        val type = type.toKmType(
            scope, platformAsNullable = !isVararg && !isClassTypeParameter && !type.isGivenTypeVariable(), isPlatformMarked = isPlatformMarked
        )
        // a raw type of Java, like the BiFunction of `merge` of a Java subclass of a raw `java.util.HashMap`,
        // which kotlin-reflect tells by the type arguments of its lower bound, like `BiFunction<Any!, Any!, Any!>`,
        // is `(BiFunction<Any!, Any!, Any?>..BiFunction<*, *, *>)` in K2, overridden by its upper bound, and not by `BiFunction<Any, Any, Any>`
        if (this.type.isRawJavaType) type.arguments.replaceAll { KmTypeProjection.STAR }
        parameter.type = type
        // a vararg parameter is typed as an array, like Array<out T> or IntArray, of its element type
        if (isVararg) {
            val platformElementType = this.type.arguments.singleOrNull()?.type?.takeIf { it.isPlatformNullable }
            parameter.varargElementType = if (platformElementType != null) {
                // the element type of a Java vararg, like Any! of Object..., accepts null elements,
                // converted anew, not to change the element type of the array type, telling the signature
                platformElementType.toKmType(scope, isPlatformMarked = isPlatformMarked)
                    .also { it.isNullable = !platformElementType.isGivenTypeVariable() }
            } else {
                varargElementType(type)
            }
        }
        parameter.declaresDefaultValue = isOptional
    }

/**
 * Whether this type is a platform type of Java, like `Any!`, accepting `null`, though not marked nullable,
 * which kotlin-reflect tells only by `Nothing?` being its subtype.
 */
private val KType.isPlatformNullable: Boolean
    get() = !isMarkedNullable && nullableNothing.isSubtypeOf(this)

private val nullableNothing: KType = typeOf<Nothing?>()

/**
 * Whether this type is a raw type of Java, like `BiFunction` of a raw `java.util.HashMap`,
 * which kotlin-reflect tells only by its Java type, a [Class] of type parameters, rather than a [ParameterizedType].
 */
private val KType.isRawJavaType: Boolean
    get() = arguments.isNotEmpty() && reflectedValue(default = false) {
        val javaType = javaType
        javaType is Class<*> && javaType.typeParameters.isNotEmpty() && (classifier as? KClass<*>)?.java == javaType
    }

/**
 * The JDK methods whose return types K2 enhances, as not nullable, or nullable, so that they are not platform types,
 * like the `T` of `get()` of `java.util.function.Supplier`, by their JVM signatures:
 * the ones of `PREDEFINED_FUNCTION_ENHANCEMENT_INFO_BY_SIGNATURE` of the compiler, of the classes which are not final,
 * compared with the copy of kotlin-reflect by `ReflectedDeclarationsTest`,
 * as kotlin-reflect applies them, though its public API still tells such a type as a platform type, like `T!`.
 */
internal val ENHANCED_RETURN_JDK_METHODS: Set<String> = setOf(
    "java/lang/Iterable.spliterator()Ljava/util/Spliterator;",
    "java/lang/ref/Reference.get()Ljava/lang/Object;",
    "java/util/Collection.parallelStream()Ljava/util/stream/Stream;",
    "java/util/Collection.stream()Ljava/util/stream/Stream;",
    "java/util/LinkedHashMap.putFirst(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/LinkedHashMap.putLast(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/LinkedHashSet.getFirst()Ljava/lang/Object;",
    "java/util/LinkedHashSet.getLast()Ljava/lang/Object;",
    "java/util/LinkedHashSet.removeFirst()Ljava/lang/Object;",
    "java/util/LinkedHashSet.removeLast()Ljava/lang/Object;",
    "java/util/LinkedList.removeFirst()Ljava/lang/Object;",
    "java/util/LinkedList.removeLast()Ljava/lang/Object;",
    "java/util/List.removeFirst()Ljava/lang/Object;",
    "java/util/List.removeLast()Ljava/lang/Object;",
    "java/util/Map.compute(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;",
    "java/util/Map.computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;",
    "java/util/Map.computeIfPresent(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;",
    "java/util/Map.merge(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;",
    "java/util/Map.putIfAbsent(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/Map.replace(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/function/BiFunction.apply(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/function/Function.apply(Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/function/Supplier.get()Ljava/lang/Object;"
)

/**
 * The JDK methods whose return types K2 enhances as nullable, of the [ENHANCED_RETURN_JDK_METHODS],
 * like the `T?` of `get()` of `java.lang.ref.Reference`, see [enhanceNullableReturn],
 * compared with the copy of kotlin-reflect by `ReflectedDeclarationsTest`.
 */
internal val NULLABLE_RETURN_JDK_METHODS: Set<String> = setOf(
    "java/lang/ref/Reference.get()Ljava/lang/Object;",
    "java/util/LinkedHashMap.putFirst(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/LinkedHashMap.putLast(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/Map.compute(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;",
    "java/util/Map.computeIfPresent(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;",
    "java/util/Map.merge(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;",
    "java/util/Map.putIfAbsent(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",
    "java/util/Map.replace(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;"
)

// the names and JVM descriptors of the methods, like `get()Ljava/lang/Object;`, see isEnhancedJdkMethod
private val enhancedReturnJdkMethodDescriptors: Set<String> =
    ENHANCED_RETURN_JDK_METHODS.mapTo(HashSet()) { it.substringAfter('.') }

// the names and JVM descriptors of the parameters of the methods, like `get()`, see isEnhancedJdkMethod
private val enhancedReturnJdkMethodParameters: Set<String> =
    ENHANCED_RETURN_JDK_METHODS.mapTo(HashSet()) { it.substringAfter('.').withoutReturnType() }

// the nullable ones, by the JVM signatures without the return types, like `java/lang/ref/Reference.get()`
private val nullableReturnJdkMethodParameters: Set<String> =
    NULLABLE_RETURN_JDK_METHODS.mapTo(HashSet()) { it.withoutReturnType() }

// a JVM signature, or descriptor, without its return type, like `get()` of `get()Ljava/lang/Object;`
private fun String.withoutReturnType(): String = substringBefore(')') + ')'

// telling most functions apart without resolving their JVM methods, see returnsPlatformType
private val enhancedReturnJdkMethodNames: Set<String> =
    ENHANCED_RETURN_JDK_METHODS.mapTo(HashSet()) { it.substringAfter('.').substringBefore('(') }

// telling most functions apart without resolving their JVM methods, see enhanceNullableReturn
private val nullableReturnJdkMethodNames: Set<String> =
    NULLABLE_RETURN_JDK_METHODS.mapTo(HashSet()) { it.substringAfter('.').substringBefore('(') }

/**
 * Whether the [method] is one of the JDK methods of the [signatures], see [ENHANCED_RETURN_JDK_METHODS],
 * or overrides one of them by the same JVM descriptor, inheriting its enhancement, where [isOverrideEnhanced],
 * like `get()` of `java.lang.ref.SoftReference` the one of `java.lang.ref.Reference`,
 * unlike an override of another descriptor, like the `String get()` of a Java interface extending `Supplier<String>`,
 * or an overload of the same name,
 * or an override of the method of a Java class described as a built-in type, like `computeIfAbsent` of `java.util.Map`,
 * by a class which is not its pure implementation, see [PURE_IMPLEMENTATIONS], like the one of `java.util.Hashtable`,
 * which sees the built-in type of platform type arguments, returning `V!`, unlike the one of `java.util.HashMap`.
 * The supertypes are walked only for a name and descriptor of the [signatures].
 */
private fun isEnhancedJdkMethod(method: Method, signatures: Set<String>, isOverrideEnhanced: (Method) -> Boolean): Boolean {
    val nameAndDescriptor = method.name + AsmType.getMethodDescriptor(method)
    if (nameAndDescriptor !in enhancedReturnJdkMethodDescriptors) return false
    if (jvmSignature(method) in signatures) return true
    if (!isOverrideEnhanced(method)) return false
    val inherited = if (AsmType.getInternalName(method.declaringClass) in PURE_IMPLEMENTATIONS) signatures else {
        signatures.filterTo(HashSet()) { it.substringBefore('.') !in BUILTIN_JAVA_COLLECTIONS }
    }
    return method.overridesAnyOf(nameAndDescriptor, inherited)
}

// the Java interfaces of the JDK described as the built-in collection types, whose methods K2 enhances, see isEnhancedJdkMethod
private val BUILTIN_JAVA_COLLECTIONS = setOf("java/lang/Iterable", "java/util/Collection", "java/util/List", "java/util/Map")

/**
 * Whether the [method] is one of the JDK methods whose return types K2 enhances as nullable, see [NULLABLE_RETURN_JDK_METHODS],
 * or overrides one of them, inheriting the nullability, also with a covariant return type, of another JVM descriptor,
 * like the `String get()` of a Java subclass of `java.lang.ref.WeakReference<String>`, returning `String?` in Kotlin,
 * unlike an overload of the same name.
 */
private fun isNullableReturnJdkMethod(method: Method): Boolean {
    val nameAndParameters = method.name + AsmType.getMethodDescriptor(method).withoutReturnType()
    if (nameAndParameters !in enhancedReturnJdkMethodParameters) return false
    return method.overridesAnyOf(nameAndParameters, nullableReturnJdkMethodParameters)
}

/**
 * Whether this method, or one of its supertypes, declares the method of the [nameAndDescriptor],
 * like `get()Ljava/lang/Object;`, or, without its return type, `get()`, of one of the [signatures],
 * JVM signatures of the same form, like `java/lang/ref/Reference.get()`.
 */
private fun Method.overridesAnyOf(nameAndDescriptor: String, signatures: Set<String>): Boolean {
    val visited = HashSet<Class<*>>()
    val pending = ArrayDeque(listOf<Class<*>>(declaringClass))
    while (pending.isNotEmpty()) {
        val clazz = pending.removeFirst()
        if (!visited.add(clazz)) continue
        if (AsmType.getInternalName(clazz) + "." + nameAndDescriptor in signatures) return true
        clazz.superclass?.let { pending += it }
        pending += clazz.interfaces
    }
    return false
}

/**
 * Whether this class is a class of the JDK, defined by the bootstrap, or the platform, class loader.
 */
internal val Class<*>.isJdkClass: Boolean
    get() = classLoader.let { it == null || it == ClassLoader.getPlatformClassLoader() }

/**
 * The JDK methods whose value parameters K2 enhances as not nullable, by their JVM signatures,
 * like `java/util/LinkedList.addFirst(Ljava/lang/Object;)V`, and the positions of these value parameters:
 * the ones of `PREDEFINED_FUNCTION_ENHANCEMENT_INFO_BY_SIGNATURE` of the compiler, of the classes which are not final,
 * compared with the copy of kotlin-reflect by `ReflectedDeclarationsTest`,
 * as kotlin-reflect applies them, though its public API still tells such a type as a platform type, like `E!`.
 */
internal val NOT_NULL_PARAMETER_JDK_METHODS: Map<String, Set<Int>> = mapOf(
    "java/util/Collection.removeIf(Ljava/util/function/Predicate;)Z" to setOf(0),
    "java/util/Iterator.forEachRemaining(Ljava/util/function/Consumer;)V" to setOf(0),
    "java/util/LinkedHashMap.putFirst(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;" to setOf(0, 1),
    "java/util/LinkedHashMap.putLast(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;" to setOf(0, 1),
    "java/util/LinkedHashSet.addFirst(Ljava/lang/Object;)V" to setOf(0),
    "java/util/LinkedHashSet.addLast(Ljava/lang/Object;)V" to setOf(0),
    "java/util/LinkedList.addFirst(Ljava/lang/Object;)V" to setOf(0),
    "java/util/LinkedList.addLast(Ljava/lang/Object;)V" to setOf(0),
    "java/util/List.addFirst(Ljava/lang/Object;)V" to setOf(0),
    "java/util/List.addLast(Ljava/lang/Object;)V" to setOf(0),
    "java/util/List.replaceAll(Ljava/util/function/UnaryOperator;)V" to setOf(0),
    "java/util/Map.compute(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;" to setOf(0, 1),
    "java/util/Map.computeIfAbsent(Ljava/lang/Object;Ljava/util/function/Function;)Ljava/lang/Object;" to setOf(0, 1),
    "java/util/Map.computeIfPresent(Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;" to setOf(0, 1),
    "java/util/Map.forEach(Ljava/util/function/BiConsumer;)V" to setOf(0),
    "java/util/Map.merge(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/function/BiFunction;)Ljava/lang/Object;" to setOf(0, 1, 2),
    "java/util/Map.putIfAbsent(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;" to setOf(0, 1),
    "java/util/Map.replace(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;" to setOf(0, 1),
    "java/util/Map.replace(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Z" to setOf(0, 1, 2),
    "java/util/Map.replaceAll(Ljava/util/function/BiFunction;)V" to setOf(0),
    "java/util/function/BiConsumer.accept(Ljava/lang/Object;Ljava/lang/Object;)V" to setOf(0, 1),
    "java/util/function/BiFunction.apply(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;" to setOf(0, 1),
    "java/util/function/BiPredicate.test(Ljava/lang/Object;Ljava/lang/Object;)Z" to setOf(0, 1),
    "java/util/function/Consumer.accept(Ljava/lang/Object;)V" to setOf(0),
    "java/util/function/Function.apply(Ljava/lang/Object;)Ljava/lang/Object;" to setOf(0),
    "java/util/function/Predicate.test(Ljava/lang/Object;)Z" to setOf(0)
)

// telling most methods apart without computing their JVM descriptors, see isNotNullClassTypeParameter
private val notNullParameterJdkMethodNames: Set<String> =
    NOT_NULL_PARAMETER_JDK_METHODS.keys.mapTo(HashSet()) { it.substringAfter('.').substringBefore('(') }

// the JVM signatures of NOT_NULL_PARAMETER_JDK_METHODS by the names and JVM descriptors of the methods,
// like `addFirst(Ljava/lang/Object;)V`, and by the positions of their value parameters, see isNotNullClassTypeParameter
private val notNullParameterJdkMethodSignatures: Map<String, Map<Int, Set<String>>> =
    NOT_NULL_PARAMETER_JDK_METHODS.entries.groupBy { it.key.substringAfter('.') }.mapValues { (_, entries) ->
        entries.flatMap { (signature, positions) -> positions.map { it to signature } }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
    }

/**
 * Whether the value parameter at the [position] of the [method], of a type parameter of its class,
 * is of the type parameter as in Kotlin, not nullable, unlike a platform type, like `E!`, accepting `null`:
 * of a JDK method of the JVM class of a built-in type, like `addFirst` of `java.util.List`, a JVM-only member of `MutableList`,
 * or of one which K2 enhances, see [NOT_NULL_PARAMETER_JDK_METHODS], also of a JDK method overriding it by the same JVM descriptor,
 * of a class which is the pure implementation of a built-in type, one of the [PURE_IMPLEMENTATIONS],
 * like `addFirst` of `java.util.ArrayList` the one of `java.util.List`, or `compute` of `java.util.HashMap` the one of `java.util.Map`,
 * unlike of another JDK class, like `compute` of `java.util.Hashtable`, which inherits the enhanced types as platform types,
 * see `PURE_IMPLEMENTATIONS`, so that `compute(null, …)` compiles, or of a Java class of the user code.
 * A JDK method overriding a member of the built-in type its class is the pure implementation of,
 * see `FakePureImplementationsProvider` of the compiler, like `add` of `java.util.ArrayList` of `MutableList`,
 * takes them as in Kotlin too, as kotlin-reflect tells by its types, which are no platform types then,
 * unlike the one of another JDK class, like `add` of `java.util.Vector`, or `push` of `java.util.LinkedList`, taking `E!`,
 * so that only a method [isConverted] from the Java method, see [toKmJavaFunction], which kotlin-reflect does not describe,
 * is told so by its class, one of the [PURE_IMPLEMENTATIONS], and by overriding a method of a built-in type,
 * see [overridesBuiltinJavaMethod].
 */
internal fun isNotNullClassTypeParameter(method: Method, position: Int, isConverted: Boolean = false): Boolean {
    val declaringClass = method.declaringClass
    if (!declaringClass.isJdkClass) return false
    // like java.util.List, described as kotlin.collections.List
    if (declaringClass.kotlin.qualifiedName != declaringClass.canonicalName) return true
    if (method.name in notNullParameterJdkMethodNames) {
        val nameAndDescriptor = method.name + AsmType.getMethodDescriptor(method)
        val signatures = notNullParameterJdkMethodSignatures[nameAndDescriptor]?.get(position)
        if (signatures != null && jvmSignature(method) in signatures) return true
        val isPure = AsmType.getInternalName(declaringClass) in PURE_IMPLEMENTATIONS
        if (signatures != null && isPure && method.overridesAnyOf(nameAndDescriptor, signatures)) return true
    }
    return isConverted && AsmType.getInternalName(declaringClass) in PURE_IMPLEMENTATIONS && overridesBuiltinJavaMethod(method)
}

/**
 * The names of the type parameters of the Java [method] which the compiler takes as given where a value parameter is of one,
 * unlike a platform type, like `U!`, accepting `null` whatever the type argument, so that `id<String>(null)` does not compile:
 * the ones of a single bound, told nullable, or not, by an annotation, like `<U extends @NonNull Object>`,
 * unlike an annotated bound among several ones, like of `<T extends Serializable & @NonNull Cloneable>`, which the compiler ignores,
 * and the ones bounded by a type parameter of a bound annotated not nullable, like the `U` of `<T extends @NonNull Object, U extends T>`,
 * or all of them, when the class of the method is marked by `@NullMarked`, see [enhanceJavaBounds],
 * whatever the mark of the method itself, and the number of the bounds, whoever declares the type argument,
 * while a mark of the method alone keeps them platform types, like the `T` of `@NullMarked <T> void take(T t)`, see [javaNullabilityOf].
 * A type parameter in a contravariant position of its bound, like the `T` of `<T extends Comparable<T>>`, stays a platform type,
 * though kotlinc 2.4.21 rejects `sort<String>(null)`, which kotlinc 2.5.0 accepts at language version 2.5, not at 2.4,
 * as both accept `null` for a type argument
 * declared by Java, like `sort<BigDecimal>(null)`, whose own supertype names it as a platform type, which no signature tells.
 */
private fun givenTypeVariableNames(method: Method): Set<String> {
    val typeParameters = method.typeParameters
    val declaring = method.declaringClass
    if (typeParameters.isEmpty() || declaring.isJdkClass || declaring.isKotlinClass) return emptySet()
    if (nullMarking(declaring) == true) return typeParameters.mapTo(HashSet()) { it.name }
    val annotated = javaNullabilities.get(declaring).methods[method.name + AsmType.getMethodDescriptor(method)]?.nullability?.bounds
    val given = typeParameters.indices.filter { typeParameters[it].bounds.size == 1 && !annotated?.get(it).isNullOrEmpty() }
        .mapTo(HashSet()) { typeParameters[it].name }
    // and the ones bounded by one of a bound annotated not nullable, maybe through others, like the U of `U extends T`
    val notNull = typeParameters.indices.filter { annotated?.get(it)?.values?.singleOrNull() == false && typeParameters[it].name in given }
        .mapTo(HashSet()) { typeParameters[it].name }
    do {
        val bounded = typeParameters.filter { typeParameter ->
            typeParameter.name !in notNull && (typeParameter.bounds.singleOrNull() as? TypeVariable<*>)
                ?.let { it.genericDeclaration == method && it.name in notNull } == true
        }
        bounded.forEach { notNull += it.name; given += it.name }
    } while (bounded.isNotEmpty())
    return given
}

/**
 * Marks the return type of the [function], converted from this one, nullable, when K2 enhances it so,
 * see [NULLABLE_RETURN_JDK_METHODS], also of a method overriding the JDK one, see [isNullableReturnJdkMethod],
 * unlike the platform type kotlin-reflect tells, rendered as not nullable,
 * like the `V` of `putFirst` of `java.util.LinkedHashMap`, which returns `V?` in Kotlin.
 */
private fun KFunction<*>.enhanceNullableReturn(function: KmFunction) {
    if (name !in nullableReturnJdkMethodNames) return
    enhanceNullableReturn(reflectedValue(default = null) { javaMethod } ?: return, function)
}

/**
 * Marks the return type of the [function], converted from the [method], nullable, see [KFunction.enhanceNullableReturn].
 */
private fun enhanceNullableReturn(method: Method, function: KmFunction) {
    if (method.name !in nullableReturnJdkMethodNames) return
    if (reflectedValue(default = false) { isNullableReturnJdkMethod(method) }) {
        function.returnType.isNullable = true
    }
}

/**
 * Whether this function, of a Java class, returns a platform type of Java, see [isPlatformNullable],
 * unless it is one of the JDK methods K2 enhances, see [ENHANCED_RETURN_JDK_METHODS],
 * or a JDK method overriding one of them by the same JVM descriptor, inheriting the enhancement, see [isEnhancedJdkMethod],
 * like `computeIfAbsent` of `java.util.HashMap`, unlike the same override of a Java class of the user code,
 * like `T get()` of a Java interface extending `java.util.function.Supplier<T>`, returning `T!`,
 * or the `String get()` of one extending `Supplier<String>`, or an overload of the same name.
 * The nullable return types are enhanced also of the overrides of the user code, see [enhanceNullableReturn].
 */
internal val KFunction<*>.returnsPlatformType: Boolean
    get() = returnsPlatformType(isEnhancementLost = false)

/**
 * Whether this function, of a Java class, returns a platform type of Java, see [returnsPlatformType],
 * also when it is one of the JDK methods K2 enhances, where [isEnhancementLost],
 * like the `get()` of `java.util.function.Supplier` inherited through a Java class of the user code not declaring it again,
 * which the compiler sees there returning `T!`.
 */
internal fun KFunction<*>.returnsPlatformType(isEnhancementLost: Boolean): Boolean {
    // kotlin-reflect tells some of the enhanced types as such, like the V of computeIfAbsent of java.util.HashMap,
    // also of java.util.Hashtable, which K2 does not enhance, see isEnhancedJdkMethod
    // and kotlin-reflect 2.5 the ones of a JDK method a method of a Java class of the user code overrides, see takesInheritedJdkEnhancement
    val isInheritedEnhancement = !returnType.isPlatformNullable && name in enhancedReturnJdkMethodNames &&
        reflectedValue(default = false) { javaMethod?.let { takesInheritedJdkEnhancement(it) } == true }
    if (!returnType.isPlatformNullable && !isEnhancementLost && !isInheritedEnhancement) {
        // or takes the type of a Kotlin member the method does not override, like put(key: Int): String for put(Integer),
        // which only a method taking parameters can be mistaken for, so that the JVM method of the others is not resolved
        if (name !in enhancedReturnJdkMethodNames) {
            if (parameters.none { it.kind == KParameter.Kind.VALUE }) return false
            val method = reflectedValue(default = null) { javaMethod } ?: return false
            return method.returnsPlatformType(isEnhancementLost = false) &&
                reflectedValue(default = false) { isReturnTypeOfKotlinMemberNotOverridden(method) }
        }
        val method = reflectedValue(default = null) { javaMethod } ?: return false
        if (method.name + AsmType.getMethodDescriptor(method) !in enhancedReturnJdkMethodDescriptors) return false
        return method.returnsPlatformType(isEnhancementLost = false)
    }
    return (reflectedValue(default = null) { javaMethod } ?: return true).returnsPlatformType(isEnhancementLost)
}

/**
 * Whether this Java method returns a platform type of Java, see [KFunction.returnsPlatformType],
 * any type but a primitive one, or one told by the nullability annotations, or by `@NullMarked`, see [javaNullabilityOf].
 */
internal fun Method.returnsPlatformType(isEnhancementLost: Boolean): Boolean {
    if (returnType.isPrimitive || javaNullabilityOf(this)?.returnType != null) return false
    if (isEnhancementLost) return true
    return !reflectedValue(default = false) {
        isEnhancedJdkMethod(this, ENHANCED_RETURN_JDK_METHODS) { it.declaringClass.isJdkClass }
    }
}

/**
 * The type of the Kotlin metadata described by this [KType], where the type parameters are in the [scope].
 *
 * A platform type of Java, like `Any!`, see [isPlatformNullable], which cannot be rendered as valid Kotlin,
 * is nullable when [platformAsNullable], like the type of a value parameter, or the bound of a type parameter,
 * where it accepts `null`, and else not nullable, like a return type, which Kotlin lets be used as such,
 * or a type argument, not to flood the signatures with the nullable types, like `Array<StackTraceElement?>`.
 *
 * A function type is stored like in the Kotlin metadata, see [KmType.decodeFunctionType]:
 * a suspend function type, which kotlin-reflect describes with `R` in place of its trailing `Continuation<R>, Any?`,
 * see [KType.isSuspendFunctionType], gets them back,
 * and the type annotations telling its receiver, its context parameters, and the names of its parameters, are kept.
 */
internal fun KType.toKmType(
    scope: ReflectedTypeParameters,
    platformAsNullable: Boolean = false,
    isPlatformMarked: ((KType) -> Boolean)? = null
): KmType {
    val type = KmType()
    type.isNullable = isMarkedNullable || (platformAsNullable && isPlatformNullable)
    val classifier = classifier
    val isSuspendFunctionType = isSuspendFunctionType
    // a FunctionN is only guessed to be a function type, which an undecodable shape does not confirm
    val isFunctionNType = classifier == FunctionN::class && isSuspendFunctionType != null && arguments.all { it.type != null }
    type.classifier = when (classifier) {
        // kotlin-reflect gives the KFunction class for the function reference types, like KFunction1<P, R>,
        // telling their arity by the type arguments, apart from KFunction<R> itself, which takes one,
        // so that a KFunction0<R> stays a KFunction<R>, and a KSuspendFunctionN is a KFunctionN,
        // as the public API cannot tell them apart, unreachable for the members of the built-in types
        KFunction::class if arguments.size > 1 -> KmClassifier.Class(FunctionTypeKind.FUNCTION_REFERENCE.metadataName(arguments.size - 1))
        // a function type of more than 22 runtime parameters, stored in the metadata as a FunctionN of its arity
        FunctionN::class if isFunctionNType ->
            KmClassifier.Class(
                FunctionTypeKind.FUNCTION.metadataName(if (isSuspendFunctionType) arguments.size else arguments.size - 1)
            )
        is KClass<*> -> KmClassifier.Class(reflectedClassName(classifier))
        is KTypeParameter -> KmClassifier.TypeParameter(scope.idOf(classifier))
        else -> KmClassifier.Class("kotlin/Any")
    }
    val arguments = arguments.map { it.toKmTypeProjection(scope, isPlatformMarked) }
    val mutableName = (type.classifier as? KmClassifier.Class)?.name?.let { MUTABLE_COLLECTION_TYPES[it] }
    if (mutableName != null && classifier is KClass<*> && isContravariantlyProjected(classifier, arguments)) {
        type.classifier = KmClassifier.Class(mutableName)
    }
    // kotlin-reflect lists the type arguments of the outer classes of an inner class, like `Outer<String>.Inner<Int>`,
    // after its own ones, while the metadata keeps them in the outer type
    val innerClass = (classifier as? KClass<*>)?.takeIf { it.isInner }
    val ownArgumentCount = innerClass?.typeParameters?.size ?: arguments.size
    if (innerClass != null && arguments.size > ownArgumentCount) {
        type.arguments += arguments.take(ownArgumentCount)
        type.outerType = outerType(innerClass, arguments.drop(ownArgumentCount))
    } else {
        type.arguments += arguments
    }
    if (isSuspendFunctionType == true && (classifier != FunctionN::class || isFunctionNType)) {
        type.isSuspend = true
        val returnType = type.arguments.removeAt(type.arguments.lastIndex)
        type.arguments += KmTypeProjection(
            KmVariance.INVARIANT,
            classType("kotlin/coroutines/Continuation").also { it.arguments += returnType }
        )
        type.arguments += KmTypeProjection(KmVariance.INVARIANT, classType("kotlin/Any", nullable = true))
    }
    annotations.forEach { annotation ->
        when (annotation) {
            is ExtensionFunctionType -> type.annotations += KmAnnotation("kotlin/ExtensionFunctionType", emptyMap())
            is ContextFunctionTypeParams -> type.annotations += KmAnnotation(
                "kotlin/ContextFunctionTypeParams", mapOf("count" to KmAnnotationArgument.IntValue(annotation.count))
            )
            is ParameterName -> type.annotations += KmAnnotation(
                "kotlin/ParameterName", mapOf("name" to KmAnnotationArgument.StringValue(annotation.name))
            )
        }
    }
    return type
}

/**
 * The mutable counterparts of the read-only collection types, by their class names,
 * like `kotlin/collections/MutableCollection` of `kotlin/collections/Collection`.
 */
internal val MUTABLE_COLLECTION_TYPES: Map<String, String> = listOf(
    "Iterable", "Collection", "List", "Set", "Map", "Iterator", "ListIterator"
).associate { "kotlin/collections/$it" to "kotlin/collections/Mutable$it" } +
    ("kotlin/collections/Map.Entry" to "kotlin/collections/MutableMap.MutableEntry")

/**
 * The indices of the covariant type parameters of the read-only collection types, by their class names,
 * like the `E` of `List<out E>`, or the `V` of `Map<K, out V>`, where a platform type of Java takes what the nullable type takes,
 * like the `(Mutable)List<String!>` of a Java `List<String>` a `List<String?>`.
 */
internal val COVARIANT_COLLECTION_ARGUMENTS: Map<String, Set<Int>> =
    listOf("Iterable", "Collection", "List", "Set", "Iterator", "ListIterator").associate { "kotlin/collections/$it" to setOf(0) } +
        ("kotlin/collections/Map" to setOf(1)) + ("kotlin/collections/Map.Entry" to setOf(0, 1))

/**
 * Whether the type of the read-only collection [kClass], like `Collection<out E>`, described by kotlin-reflect,
 * takes an `in` projection, the [arguments], of a type parameter it declares `out`, like `Collection<in E>`,
 * which conflicts with its variance, so that it stands for a Java type seen as a flexible collection type,
 * like `(Mutable)Collection<in E!>!` of `Collection<? super E>`, callable only as its mutable counterpart,
 * like `MutableCollection<in E>`, see [MUTABLE_COLLECTION_TYPES].
 */
private fun isContravariantlyProjected(kClass: KClass<*>, arguments: List<KmTypeProjection>): Boolean {
    val typeParameters = kClass.typeParameters
    return arguments.withIndex().any { (index, argument) ->
        argument.variance == KmVariance.IN && typeParameters.getOrNull(index)?.variance == KVariance.OUT
    }
}

/**
 * The Kotlin class name of the [kClass], like `java/util/Map.Entry`, told by its Java class, see [kotlinClassName],
 * as its fully qualified name does not tell where its package ends, like for a package `com.example.Api`,
 * but of a type mapped to a JVM type, like `kotlin/collections/Map.Entry` of `java.util.Map.Entry`,
 * whose fully qualified name is a built-in one, of the `kotlin.*` packages, starting with lowercase letters.
 */
private fun reflectedClassName(kClass: KClass<*>): String {
    val qualifiedName = kClass.qualifiedName
    // the class of a mutable collection type has no Java class, like the one of the MutableCollection<Int> kotlin-reflect tells
    // of the addAll2(Collection<Integer>) of a Java class overriding a Kotlin member taking it
    val javaClass = reflectedValue<Class<*>?>(default = null) { kClass.java }
    return if (qualifiedName != null && qualifiedName != javaClass?.canonicalName) {
        kotlinClassName(qualifiedName)
    } else {
        kotlinClassName(kClass.java)
    }
}

private fun KTypeProjection.toKmTypeProjection(
    scope: ReflectedTypeParameters,
    isPlatformMarked: ((KType) -> Boolean)? = null
): KmTypeProjection {
    val projectionType = type ?: return KmTypeProjection.STAR
    val type = projectionType.toKmType(scope, isPlatformMarked = isPlatformMarked)
    if (isPlatformMarked != null && !projectionType.isMarkedNullable && projectionType.isPlatformNullable && isPlatformMarked(projectionType)) {
        type.mark(JAVA_PLATFORM_MARKER)
    }
    return KmTypeProjection(variance?.toKmVariance() ?: KmVariance.INVARIANT, type)
}

/**
 * The type of the class enclosing the inner class [innerClass], with the [arguments] of its own type parameters,
 * followed by the ones of its outer classes, if it is an inner class too, or `null` if it cannot be told.
 */
private fun outerType(innerClass: KClass<*>, arguments: List<KmTypeProjection>): KmType? {
    val outerClass = innerClass.java.declaringClass?.kotlin ?: return null
    val ownArgumentCount = outerClass.typeParameters.size
    return KmType().also { type ->
        type.classifier = KmClassifier.Class(reflectedClassName(outerClass))
        type.arguments += arguments.take(ownArgumentCount)
        if (outerClass.isInner && arguments.size > ownArgumentCount) {
            type.outerType = outerType(outerClass, arguments.drop(ownArgumentCount))
        }
    }
}

private fun KVariance.toKmVariance(): KmVariance = when (this) {
    KVariance.INVARIANT -> KmVariance.INVARIANT
    KVariance.IN -> KmVariance.IN
    KVariance.OUT -> KmVariance.OUT
}

/*
 * The declarations of the members of the Java classes which kotlin-reflect cannot describe, see [toKmJavaFunction],
 * converted from the Java reflection to the Kotlin metadata as kotlin-reflect would describe them,
 * which `ReflectedDeclarationsTest` compares on the members of the JDK classes it describes.
 */

/**
 * The declaration of this Java method in the Kotlin metadata, see [toKmFunction], converted from the Java reflection,
 * where the type parameters of its class are the [typeParameters], see [ReflectedTypeParameters],
 * when kotlin-reflect cannot describe it, like the members of `java.util.LinkedHashSet` since JDK 21,
 * on all of which it fails at once, as on its inherited `clone()`,
 * or describes another class, like the read-only built-in type `ListIterator` of `java.util.ListIterator`,
 * whose `set(E)` it does not tell.
 * The types are converted as kotlin-reflect converts them, see [toKmJavaType],
 * nullable, or not, as the nullability annotations tell, see [enhanceJavaNullability],
 * and enhanced like the ones of the JDK methods it describes, see [enhanceDefinitelyNotNull], and [enhanceNullableReturn].
 * An open method of a final class, the [isFinalClass], is final, see [finalIn].
 * Of a class reached through a raw supertype, [isErased], its types are the erasures, as the compiler sees them,
 * like `convert(Any!, Any!): Any!` of `<U> U convert(Object, U)`, of raw types, like `List<Any?>`, see [toKmJavaType],
 * while its type parameters are still declared.
 */
internal fun Method.toKmJavaFunction(
    typeParameters: ReflectedTypeParameters,
    isFinalClass: Boolean,
    isErased: Boolean = false
): KmFunction {
    val scope = typeParameters.withOwnNamed(this.typeParameters.map { it.name })
    val function = KmFunction(name)
    function.visibility = javaVisibility(modifiers)
    function.isOperator = isJavaOperator(this)
    function.modality = when {
        Modifier.isAbstract(modifiers) -> Modality.ABSTRACT
        Modifier.isFinal(modifiers) || Modifier.isPrivate(modifiers) || isFinalClass -> Modality.FINAL
        else -> Modality.OPEN
    }
    this.typeParameters.mapTo(function.typeParameters) { typeVariable ->
        KmTypeParameter(typeVariable.name, scope.idOf(typeVariable.name), KmVariance.INVARIANT).also { typeParameter ->
            // like the implicit Any! bound of a Java type parameter, which admits nullable type arguments
            typeVariable.bounds.mapTo(typeParameter.upperBounds) { it.toKmJavaType(scope, platformAsNullable = true) }
        }
    }
    val givenTypeVariables = if (this.typeParameters.isEmpty() || isErased) emptySet() else {
        reflectedValue(default = emptySet()) { givenTypeVariableNames(this) }
    }
    fun Type?.isGivenTypeVariable(): Boolean = this is TypeVariable<*> && genericDeclaration is Method && name in givenTypeVariables
    parameters.withIndex().mapTo(function.valueParameters) { (position, parameter) ->
        // the name told by the class file, or else the one of its position, like arg0, as kotlin-reflect names it
        KmValueParameter(if (parameter.isNamePresent) parameter.name else "arg$position").also { valueParameter ->
            // nullable like the one kotlin-reflect describes, and star projected when raw, see toKmValueParameter
            val type = if (isErased) parameter.type else parameter.parameterizedType
            val isClassTypeParameter = type is TypeVariable<*> && type.genericDeclaration is Class<*> &&
                reflectedValue(default = true) { isNotNullClassTypeParameter(this, position, isConverted = true) }
            valueParameter.type = type.toKmJavaType(
                scope, platformAsNullable = !parameter.isVarArgs && !isClassTypeParameter && !type.isGivenTypeVariable()
            )
            if (type is Class<*> && type.typeParameters.isNotEmpty()) valueParameter.type.arguments.replaceAll { KmTypeProjection.STAR }
            // the platform types nested in it, marked to be rendered as the widest type kotlinc accepts, see widenedParameterType
            valueParameter.type.markJavaPlatformTypes(type) { it.isGivenTypeVariable() }
            if (parameter.isVarArgs) {
                val elementType = when (type) {
                    is GenericArrayType -> type.genericComponentType
                    is Class<*> -> type.componentType
                    else -> null
                }
                valueParameter.varargElementType = if (elementType != null && !(elementType is Class<*> && elementType.isPrimitive)) {
                    elementType.toKmJavaType(scope).also {
                        it.isNullable = !elementType.isGivenTypeVariable()
                        it.markJavaPlatformTypes(elementType) { type -> type.isGivenTypeVariable() }
                    }
                } else {
                    varargElementType(valueParameter.type)
                }
            }
        }
    }
    function.returnType = (if (isErased) returnType else genericReturnType).toKmJavaType(scope)
    enhanceDefinitelyNotNull(this, function)
    enhanceNullableReturn(this, function)
    enhanceJavaNullability(this, function)
    return function
}

/**
 * Whether the Java [method] can be called as an operator, as kotlin-reflect tells, see [KFunction.isOperator],
 * by its name and shape, like `get(int)`, `plus(BigInteger)`, or `compareTo(T)` returning `int`,
 * but not one of a single vararg parameter, like `contains(Object...)`, unlike `get(int...)`,
 * the operator conventions of the compiler, and the ones of the members a Java class overrides of the built-in types,
 * see [overridesBuiltinJavaMethod].
 * Not told are the conventions of the delegated properties, `getValue`, `setValue`, and `provideDelegate`,
 * though the compiler takes such a Java method for an operator too, like `val v: String by x` of a Java `getValue(Object, KProperty)`.
 */
private fun isJavaOperator(method: Method): Boolean {
    val count = method.parameterCount
    val returnType = method.returnType
    val isValueOnly = !method.isVarArgs
    return when (method.name) {
        "invoke" -> true
        // a vararg one too, like `get(int...)`, called like `x[1, 2]`
        "get" -> count >= 1
        "set" -> count >= 2 && isValueOnly
        "contains" -> count == 1 && isValueOnly && returnType == java.lang.Boolean.TYPE
        "hasNext" -> count == 0 && returnType == java.lang.Boolean.TYPE
        "compareTo" -> count == 1 && isValueOnly && returnType == Integer.TYPE
        "iterator", "next", "unaryPlus", "unaryMinus", "not" -> count == 0
        "inc", "dec" -> count == 0 && method.declaringClass.isAssignableFrom(returnType)
        "plus", "minus", "times", "div", "rem", "rangeTo", "rangeUntil" -> count == 1 && isValueOnly
        "plusAssign", "minusAssign", "timesAssign", "divAssign", "remAssign" -> count == 1 && isValueOnly && returnType == Void.TYPE
        else -> count == 0 && method.name.startsWith("component") && method.name.removePrefix("component").toIntOrNull()?.let { it > 0 } == true
    }
}

/**
 * The declaration of this Java field in the Kotlin metadata, see [toKmProperty], converted from the Java reflection,
 * like a method, see [toKmJavaFunction], a `var`, unless final.
 */
internal fun Field.toKmJavaProperty(typeParameters: ReflectedTypeParameters): KmProperty {
    val property = KmProperty(name)
    property.visibility = javaVisibility(modifiers)
    property.modality = Modality.FINAL
    if (!Modifier.isFinal(modifiers)) {
        property.isVar = true
        property.setter = KmPropertyAccessorAttributes().also { it.visibility = property.visibility }
    }
    property.returnType = genericType.toKmJavaType(typeParameters)
    return property
}

/**
 * The visibility of a Java member of the [modifiers], as kotlin-reflect tells it, see [reflectedVisibility],
 * which tells no visibility of a package-private one, nor of a protected one, also visible within its package.
 */
private fun javaVisibility(modifiers: Int): Visibility = when {
    Modifier.isPublic(modifiers) -> Visibility.PUBLIC
    Modifier.isPrivate(modifiers) -> Visibility.PRIVATE
    else -> Visibility.LOCAL
}

/**
 * The type of the Kotlin metadata converted from this Java type, as kotlin-reflect converts it, see [KType.toKmType],
 * where the type variables are in the [scope]:
 * a Java class mapped to a Kotlin one, like `kotlin/Int` of `int` or `java.lang.Integer`, or `kotlin/collections/List`
 * of `java.util.List`, the read-only one, but in a contravariant projection, see [isContravariantlyProjected],
 * an array, like `Array<String>`, or `IntArray`, a wildcard, like `? super E`, a projection, like `in E`,
 * and a platform type nullable when [platformAsNullable], unless of a primitive type.
 */
internal fun Type.toKmJavaType(scope: ReflectedTypeParameters, platformAsNullable: Boolean = false): KmType = when (this) {
    is Class<*> if isArray && !componentType.isPrimitive ->
        classType("kotlin/Array", nullable = platformAsNullable).also { type ->
            type.arguments += KmTypeProjection(KmVariance.INVARIANT, componentType.toKmJavaType(scope))
        }
    // a raw type, like the `List<Any?>` of `List`, of the type arguments of nullable `Any`, like kotlin-reflect describes it,
    // but of a bounded type parameter, like of the Enum of `Class<? extends Enum>`, on which kotlin-reflect fails, a star projection,
    // not to convert the bound of a recursive one, like the `E extends Enum<E>` of Enum, see javaClassType
    is Class<*> -> javaClassType(this, typeParameters.map { it.toRawTypeArgument() }).also { it.isNullable = platformAsNullable && !isPrimitive }
    is ParameterizedType -> javaClassType(rawType as Class<*>, actualTypeArguments.map { it.toKmJavaTypeProjection(scope) }).also { type ->
        type.isNullable = platformAsNullable
        // the type arguments of an outer class of an inner class, like `Outer<String>.Inner`, are kept in its outer type
        val owner = ownerType
        if (owner is ParameterizedType && !Modifier.isStatic((rawType as Class<*>).modifiers)) {
            type.outerType = owner.toKmJavaType(scope)
        }
    }
    is GenericArrayType -> classType("kotlin/Array", nullable = platformAsNullable).also { type ->
        type.arguments += KmTypeProjection(KmVariance.INVARIANT, genericComponentType.toKmJavaType(scope))
    }
    is TypeVariable<*> -> typeParameterType(scope.idOf(name)).also { it.isNullable = platformAsNullable }
    // a wildcard is a type argument only, see toKmJavaTypeProjection, as its bound otherwise
    is WildcardType -> (lowerBounds.firstOrNull() ?: upperBounds.firstOrNull() ?: Any::class.java).toKmJavaType(scope, platformAsNullable)
    else -> classType("kotlin/Any", nullable = platformAsNullable)
}

/**
 * The type of the Java [clazz], given the type [projections], see [toKmJavaType].
 */
private fun javaClassType(clazz: Class<*>, projections: List<KmTypeProjection>): KmType {
    val kClass = clazz.kotlin
    val type = classType(if (clazz == Void.TYPE) "kotlin/Unit" else reflectedClassName(kClass))
    val mutableName = (type.classifier as? KmClassifier.Class)?.name?.let { MUTABLE_COLLECTION_TYPES[it] }
    if (mutableName != null && isContravariantlyProjected(kClass, projections)) {
        type.classifier = KmClassifier.Class(mutableName)
    }
    type.arguments += projections
    return type
}

/**
 * The type argument of a raw type for this type variable, see [toKmJavaType]:
 * nullable `Any` of an unbounded one, or else a star projection.
 */
private fun TypeVariable<*>.toRawTypeArgument(): KmTypeProjection =
    if (bounds.all { it == Any::class.java }) KmTypeProjection(KmVariance.INVARIANT, classType("kotlin/Any", nullable = true)) else KmTypeProjection.STAR

/**
 * The projection of the Kotlin metadata converted from this type argument of Java, see [toKmJavaType],
 * like `*` of `?`, `out T` of `? extends T`, or `in T` of `? super T`.
 */
private fun Type.toKmJavaTypeProjection(scope: ReflectedTypeParameters): KmTypeProjection {
    if (this !is WildcardType) return KmTypeProjection(KmVariance.INVARIANT, toKmJavaType(scope))
    lowerBounds.firstOrNull()?.let { return KmTypeProjection(KmVariance.IN, it.toKmJavaType(scope)) }
    val upperBound = upperBounds.firstOrNull()?.takeUnless { it == Any::class.java } ?: return KmTypeProjection.STAR
    return KmTypeProjection(KmVariance.OUT, upperBound.toKmJavaType(scope))
}

/**
 * The nullability annotations of Java, by their descriptors, which the compiler reads, like kotlin-reflect,
 * telling a type nullable, like `@org.jetbrains.annotations.Nullable`, see [javaNullabilityOf]:
 * the `NULLABLE_ANNOTATIONS` of `JvmAnnotationNames` of the compiler, and the ones of JSpecify, which K2 reads as strict.
 */
private val NULLABLE_ANNOTATIONS: Set<String> = setOf(
    "org.jetbrains.annotations.Nullable",
    "androidx.annotation.Nullable",
    "android.support.annotation.Nullable",
    "android.annotation.Nullable",
    "com.android.annotations.Nullable",
    "org.eclipse.jdt.annotation.Nullable",
    "org.checkerframework.checker.nullness.qual.Nullable",
    "org.checkerframework.checker.nullness.compatqual.NullableDecl",
    "org.checkerframework.checker.nullness.compatqual.NullableType",
    "javax.annotation.Nullable",
    "javax.annotation.CheckForNull",
    "edu.umd.cs.findbugs.annotations.CheckForNull",
    "edu.umd.cs.findbugs.annotations.Nullable",
    "edu.umd.cs.findbugs.annotations.PossiblyNull",
    "io.reactivex.annotations.Nullable",
    "io.reactivex.rxjava3.annotations.Nullable",
    "org.jspecify.annotations.Nullable",
    "org.jspecify.nullness.Nullable"
).mapTo(HashSet()) { "L" + it.replace('.', '/') + ";" }

/**
 * The nullability annotations of Java telling a type not nullable, like `@org.jetbrains.annotations.NotNull`,
 * like the [NULLABLE_ANNOTATIONS]: the `NOT_NULL_ANNOTATIONS` of `JvmAnnotationNames` of the compiler, the ones of JSpecify,
 * and `javax.annotation.Nonnull` of JSR-305, which K2 reads as strict too, as nullable of a `when` of `MAYBE`, or `NEVER`,
 * and as telling nothing of an `UNKNOWN` one, see [JSR305_NONNULL].
 */
private val NOT_NULL_ANNOTATIONS: Set<String> = setOf(
    "org.jetbrains.annotations.NotNull",
    "edu.umd.cs.findbugs.annotations.NonNull",
    "androidx.annotation.NonNull",
    "android.support.annotation.NonNull",
    "android.annotation.NonNull",
    "com.android.annotations.NonNull",
    "org.eclipse.jdt.annotation.NonNull",
    "org.checkerframework.checker.nullness.qual.NonNull",
    "org.checkerframework.checker.nullness.compatqual.NonNullDecl",
    "org.checkerframework.checker.nullness.compatqual.NonNullType",
    "lombok.NonNull",
    "io.reactivex.annotations.NonNull",
    "io.reactivex.rxjava3.annotations.NonNull",
    "org.jspecify.annotations.NonNull",
    "org.jspecify.nullness.NonNull",
    "javax.annotation.Nonnull"
).mapTo(HashSet()) { "L" + it.replace('.', '/') + ";" }

// javax.annotation.Nonnull, of the nullability told by its `when`, see NOT_NULL_ANNOTATIONS
private const val JSR305_NONNULL = "Ljavax/annotation/Nonnull;"

/**
 * The nullability of the types of a Java method, of its return type, at the [RETURN_TYPE] position, and of its parameters,
 * by their positions, told by its annotations, see [NULLABLE_ANNOTATIONS], or inherited from the methods it overrides,
 * `true` of a nullable type, `false` of a not nullable one, none of a platform type:
 * of the [types] themselves, and of the [nested] ones, by the type paths of the class file, see [nestedType],
 * like `List<String?>` of `List<@Nullable String>`, or `Array<String?>` of `@Nullable String []` of a type annotation,
 * and of the types not annotated otherwise, not nullable, when [isNullMarked], see [nullMarking],
 * but the ones at the [platform] positions, of platform types, where the mark and an overridden method disagree,
 * while the type variables of its class at the [inheritedMarks] positions, kept as given by the mark,
 * are not nullable in the overrides, see [EffectiveJavaNullabilities],
 * and the type variables of its class at the [asGiven] positions, given for such a type variable of a method it overrides,
 * like the `X` of `take(X)` of a `Mid<X> extends Base<X>` not marked, are kept as given too, no platform types,
 * and of the bounds of its type parameters, by the indices of the type parameters, and of their bounds, in the class file,
 * see [enhanceJavaBounds], like `<U : Any>` of `<U extends @NotNull Object>`.
 */
internal class JavaNullability(
    val types: Map<Int, Boolean>,
    val nested: Map<Int, Map<String, Boolean>>,
    val isNullMarked: Boolean,
    val platform: Set<Int> = emptySet(),
    val inheritedMarks: Set<Int> = emptySet(),
    val bounds: Map<Int, Map<Int, Boolean>> = emptyMap(),
    val asGiven: Set<Int> = emptySet()
) {

    /**
     * The nullability of the return type, or `null` of a platform type, see [types].
     */
    val returnType: Boolean? get() = types[RETURN_TYPE] ?: false.takeIf { isMarkedNotNull(RETURN_TYPE) }

    /**
     * Whether the type at the [position], not annotated, is not nullable, as marked by `@NullMarked`, see [platform],
     * or a type variable kept as given, see [asGiven].
     */
    fun isMarkedNotNull(position: Int): Boolean = (isNullMarked && position !in platform) || position in asGiven

}

/**
 * Marks the types of the [function], converted from the [method], nullable, or not, as its nullability annotations tell,
 * see [javaNullabilityOf], which kotlin-reflect, reading the annotations retained at runtime only, does not tell of most,
 * like of `@org.jetbrains.annotations.NotNull`, retained in the class file only, which the compiler reads,
 * winning over the enhancements of the JDK methods it overrides, see [enhanceNullableReturn].
 * A type variable annotated not nullable is definitely not nullable, like `T & Any`, not nullable whatever is given for it,
 * while one not annotated of a method marked by `@NullMarked` stays as given, like `T`, see [nullMarking],
 * but a type variable of the method itself, when only the method is marked, not its class, see [givenTypeVariableNames],
 * a platform type, like `T!`, nullable as the type of a value parameter, like in a method not marked,
 * and also where the mark tells the other types exactly: as the element of a vararg, and as a type argument
 * of a covariant type parameter of a read-only collection type, see [markPlatformTypeVariables].
 * The bounds of its type parameters are marked alike, see [enhanceJavaBounds].
 */
private fun enhanceJavaNullability(method: Method, function: KmFunction) {
    val nullability = javaNullabilityOf(method)
    reflectedValue(default = Unit) { enhanceJavaBounds(method, function, nullability) }
    if (nullability == null) return
    // as annotated, or else not nullable, when marked by @NullMarked
    fun KmType.enhance(position: Int, isNullable: Boolean?) = when (isNullable) {
        null -> if (nullability.isMarkedNotNull(position)) markNullable(isNullable = false) else Unit
        else -> markNullable(isNullable, isDefinitelyNonNull = !isNullable)
    }
    fun enhance(position: Int, type: KmType, javaType: Class<*>, varargElementType: KmType?) {
        if (javaType.isPrimitive) return
        type.enhance(position, nullability.types[position])
        val nested = nullability.nested[position].orEmpty()
        nested.forEach { (path, isNullable) -> type.nestedType(path)?.markNullable(isNullable, isDefinitelyNonNull = !isNullable) }
        // the element of a vararg parameter, rendered on its own, like the `String` of `vararg values: String`
        if (varargElementType != null && javaType.componentType?.isPrimitive == false) {
            varargElementType.enhance(position, nested[ARRAY_ELEMENT])
        }
        // the nested types told, annotated, or marked by @NullMarked, see javaNullabilityTold, are no platform types,
        // nor the ones nested in the element of a vararg parameter, rendered on its own
        if (position == RETURN_TYPE) return
        if (nullability.isNullMarked) {
            type.unmarkNestedPlatformTypes()
            varargElementType?.unmarkNestedPlatformTypes()
        } else {
            nested.keys.forEach { path ->
                type.nestedType(path)?.unmarkPlatformType()
                if (path.startsWith(ARRAY_ELEMENT)) varargElementType?.nestedType(path.removePrefix(ARRAY_ELEMENT))?.unmarkPlatformType()
            }
        }
    }
    enhance(RETURN_TYPE, function.returnType, method.returnType, varargElementType = null)
    // the type variables of the method, which only its own mark tells nothing of, platform types
    val platformTypeVariables = if (!nullability.isNullMarked || method.typeParameters.isEmpty()) emptySet() else {
        reflectedValue(default = emptySet()) {
            if (nullMarking(method.declaringClass) == true) emptySet() else {
                method.typeParameters.mapTo(HashSet()) { it.name } - givenTypeVariableNames(method)
            }
        }
    }
    function.valueParameters.forEachIndexed { position, parameter ->
        val javaType = method.parameterTypes.getOrNull(position) ?: return@forEachIndexed
        enhance(position, parameter.type, javaType, parameter.varargElementType)
        if (platformTypeVariables.isNotEmpty()) {
            reflectedValue(default = Unit) {
                val genericType = method.genericParameterTypes.getOrNull(position) ?: return@reflectedValue
                val annotated = nullability.nested[position].orEmpty().keys.mapTo(HashSet()) { it.replace("*", "") }
                markPlatformTypeVariables(parameter, genericType, platformTypeVariables, annotated)
            }
        }
    }
}

/**
 * Marks the type variables of a Java method which are platform types, the [platformTypeVariables], by their names,
 * see [enhanceJavaNullability], nullable where they are nested in the [genericType] of the value [parameter],
 * and nullable is what kotlinc takes there, unless [annotated], by the type paths of the class file, see [nestedType]:
 * as the element of a vararg, like the `U?` of `vararg values: U?` of `U...`, so that `each<String>(null)` compiles,
 * and as a type argument of a covariant type parameter of a read-only collection type, see [COVARIANT_COLLECTION_ARGUMENTS],
 * like the `List<U?>` of `List<U>`, so that `all<String>(listOf(null))` compiles, also nested in one, or the bound of `? extends U`,
 * unlike any other type argument, like the `U` of `Comparator<U>`, or of an array `U[]`, where the platform type takes
 * both `U` and `U?`, which neither rendering tells, and which stays as in a method not marked.
 */
private fun markPlatformTypeVariables(
    parameter: KmValueParameter,
    genericType: Type,
    platformTypeVariables: Set<String>,
    annotated: Set<String>
) {
    fun Type.isPlatformTypeVariable() = this is TypeVariable<*> && genericDeclaration is Method && name in platformTypeVariables
    fun mark(type: KmType, javaType: Type, path: String) {
        when (javaType) {
            is TypeVariable<*> -> if (javaType.isPlatformTypeVariable() && path.isNotEmpty() && path !in annotated && !type.isDefinitelyNonNull) {
                type.isNullable = true
            }
            is ParameterizedType -> {
                val covariant = COVARIANT_COLLECTION_ARGUMENTS[(type.classifier as? KmClassifier.Class)?.name].orEmpty()
                javaType.actualTypeArguments.forEachIndexed { index, argument ->
                    val projection = type.arguments.getOrNull(index)
                    val argumentType = projection?.type
                    if (index !in covariant || argumentType == null || projection.variance == KmVariance.IN) return@forEachIndexed
                    val bound = if (argument !is WildcardType) argument else {
                        argument.upperBounds.firstOrNull()?.takeIf { argument.lowerBounds.isEmpty() } ?: return@forEachIndexed
                    }
                    mark(argumentType, bound, "$path$index;")
                }
            }
        }
    }
    mark(parameter.type, genericType, path = "")
    val elementType = parameter.varargElementType
    if (elementType != null && ARRAY_ELEMENT !in annotated && !elementType.isDefinitelyNonNull &&
        (genericType as? GenericArrayType)?.genericComponentType?.isPlatformTypeVariable() == true
    ) {
        elementType.isNullable = true
    }
}

/**
 * Marks the bounds of the type parameters of the [function], converted from the [method], nullable, or not,
 * as the [nullability] tells, see [JavaNullability.bounds], or else not nullable, when its class is marked by `@NullMarked`,
 * by itself, an outer class, or its package, see [nullMarking], whatever the mark of the method itself,
 * like `<U : Any>` of `<U>`, or `<V : Number>` of `<V extends Number>`, as the compiler reads them,
 * unlike kotlin-reflect, which tells them as platform types, nullable then.
 * The class file numbers the bounds of a type parameter from `1` when the first one is an interface,
 * the `0` standing for the class bound, which reflection leaves out then.
 */
private fun enhanceJavaBounds(method: Method, function: KmFunction, nullability: JavaNullability?) {
    if (method.typeParameters.isEmpty()) return
    val declaring = method.declaringClass
    if (declaring.isJdkClass || declaring.isKotlinClass) return
    val isNullMarked = nullMarking(declaring) == true
    val annotatedBounds = nullability?.bounds.orEmpty()
    if (annotatedBounds.isEmpty() && !isNullMarked) return
    method.typeParameters.forEachIndexed { index, typeVariable ->
        val typeParameter = function.typeParameters.getOrNull(index) ?: return@forEachIndexed
        val bounds = typeVariable.bounds
        val first = bounds.firstOrNull()
        val firstClass = (first as? ParameterizedType)?.rawType ?: first
        val offset = if ((firstClass as? Class<*>)?.isInterface == true) 1 else 0
        val annotated = annotatedBounds[index].orEmpty()
        typeParameter.upperBounds.forEachIndexed { boundIndex, bound ->
            when (val isNullable = annotated[boundIndex + offset]) {
                null -> if (isNullMarked) bound.markNullable(isNullable = false)
                else -> bound.markNullable(isNullable)
            }
        }
    }
}

/**
 * The nullability of the bounds of the type parameters of a Java method, as the compiler reads them for an override, see [javaBounds]:
 * of each bound of each type parameter, as [annotated], nullable, `true`, or not, `false`, or `null` if it is not,
 * of the annotated types [nested] in each, by their type paths, see [nestedType], but the bound of a wildcard,
 * and whether the class of the method [isMarked] by `@NullMarked`, so that the types not annotated are not nullable,
 * while they are platform types otherwise, of either nullability, also the ones nested in an annotated bound,
 * like the `T` of `T extends @NonNull Comparable<T>`.
 */
internal class JavaBounds(val annotated: List<List<Boolean?>>, val nested: List<List<Map<String, Boolean>>>, val isMarked: Boolean)

/**
 * The nullability of the bounds of the type parameters of the Java [method], see [JavaBounds], like [enhanceJavaBounds] reads it,
 * none told of a method of a JDK class, or of a Kotlin one.
 */
internal fun javaBounds(method: Method): JavaBounds = reflectedValue(default = JavaBounds(emptyList(), emptyList(), isMarked = false)) {
    val declaring = method.declaringClass
    val isTold = !declaring.isJdkClass && !declaring.isKotlinClass
    val key = method.name + AsmType.getMethodDescriptor(method)
    val classNullability = if (isTold) javaNullabilities.get(declaring) else null
    val annotatedBounds = classNullability?.methods?.get(key)?.nullability?.bounds.orEmpty()
    val nestedBounds = classNullability?.nestedBounds?.get(key).orEmpty()
    // the class file numbers the bounds from 1 when the first one is an interface, see enhanceJavaBounds
    val offsets = method.typeParameters.map { typeVariable ->
        val first = typeVariable.bounds.firstOrNull()
        val firstClass = (first as? ParameterizedType)?.rawType ?: first
        if ((firstClass as? Class<*>)?.isInterface == true) 1 else 0
    }
    JavaBounds(
        annotated = method.typeParameters.mapIndexed { index, typeVariable ->
            typeVariable.bounds.indices.map { annotatedBounds[index]?.get(it + offsets[index]) }
        },
        nested = method.typeParameters.mapIndexed { index, typeVariable ->
            typeVariable.bounds.indices.map { nestedBounds[index to it + offsets[index]].orEmpty() }
        },
        isMarked = isTold && nullMarking(declaring) == true
    )
}

/**
 * The nullability of the value parameter at the [position] of the Java [method], of a type variable of the method,
 * or an array of it, as an override declares it: nullable, `true`, as annotated, or as given, `false`,
 * like the `T` of `two(x: T)`, when annotated not nullable, or marked by `@NullMarked`, by the method itself too,
 * see [javaNullabilityOf], like the array, and its elements, then, unless annotated,
 * or `null` of a platform type, which an override declares as `T`, or as `T?`, also when the compiler takes
 * the type variable as given for a call, like one of an annotated bound, see [givenTypeVariableNames].
 */
internal fun javaTypeVariableParameterNullability(method: Method, position: Int): Boolean? = reflectedValue(default = null) {
    val declaring = method.declaringClass
    if (declaring.isJdkClass || declaring.isKotlinClass) return@reflectedValue null
    val nullability = javaNullabilityOf(method) ?: return@reflectedValue null
    val isArray = method.parameterTypes.getOrNull(position)?.isArray == true
    when {
        isArray -> false.takeIf {
            nullability.isNullMarked && nullability.types[position] != true && nullability.nested[position].isNullOrEmpty()
        }
        else -> nullability.types[position] ?: false.takeIf { nullability.isNullMarked }
    }
}

/**
 * The nullability the annotation of the parameter at the [position] of the Java [method] tells, of a user class,
 * like `false` of a `@NonNull E`, or `null` if not annotated, whatever the mark of its class, unlike [javaTypeVariableParameterNullability].
 */
internal fun javaParameterAnnotatedNullability(method: Method, position: Int): Boolean? = reflectedValue(default = null) {
    val declaring = method.declaringClass
    if (declaring.isJdkClass || declaring.isKotlinClass) return@reflectedValue null
    javaNullabilityOf(method)?.types?.get(position)
}

// a type told nullable, or not, no platform type, see JAVA_PLATFORM_MARKER
private fun KmType.unmarkPlatformType() {
    annotations.removeAll { it.className == JAVA_PLATFORM_MARKER }
}

// the types nested in this one told nullable, or not, see unmarkPlatformType
private fun KmType.unmarkNestedPlatformTypes() {
    arguments.forEach { argument -> argument.type?.let { it.unmarkPlatformType(); it.unmarkNestedPlatformTypes() } }
}

// a nullable type is never definitely not nullable, like the V & Any of the Map methods, see enhanceDefinitelyNotNull,
// and only a type parameter is, when told so
private fun KmType.markNullable(isNullable: Boolean, isDefinitelyNonNull: Boolean = false) {
    this.isNullable = isNullable
    if (isNullable) {
        this.isDefinitelyNonNull = false
    } else if (isDefinitelyNonNull && classifier is KmClassifier.TypeParameter) {
        this.isDefinitelyNonNull = true
    }
}

/**
 * The type nested in this one at the type [path] of the class file, see [TypePath], or `null` if this type does not tell it:
 * a type argument, like `0;`, an array element, `[`, the bound of a wildcard, `*`, the projection of which is its type already,
 * but within an inner class, `.`, of the type arguments of the outer classes kept in its outer type, see [toKmJavaType].
 */
private fun KmType.nestedType(path: String): KmType? {
    var type: KmType = this
    var index = 0
    while (index < path.length) {
        when (val step = path[index]) {
            '[' -> type = type.takeIf { (it.classifier as? KmClassifier.Class)?.name == "kotlin/Array" }?.arguments?.singleOrNull()?.type
                ?: return null
            '*' -> {}
            in '0'..'9' -> {
                val end = path.indexOf(';', index)
                type = type.arguments.getOrNull(path.substring(index, end).toInt())?.type ?: return null
                index = end
            }
            else -> return null
        }
        index++
    }
    return type
}

/**
 * The nullability of the [method] told by its annotations, see [JavaNullability], or `null` if none is annotated,
 * and it is not marked by `@NullMarked`, see [nullMarking],
 * read from the class file, as the annotations which the compiler reads, like `@org.jetbrains.annotations.NotNull`,
 * are mostly not retained at runtime: the type annotations, of the types themselves, like `@org.jspecify.annotations.Nullable String`,
 * of their type arguments, and of the elements of an array, and the declaration annotations,
 * but the ones applying to a type annotated by them too, like `@org.jetbrains.annotations.Nullable String[]`,
 * of both targets, which the compiler applies to the elements of the array, as javac writes the type annotation there.
 * The types take the nullability of the methods the [method] overrides directly, like the compiler does,
 * of the same JVM descriptor, or of the one of a bridge of the class declaring it, like `resolve(Object)` of `resolve(String)`
 * overriding the `resolve(T)` of `Base<String>`, also the not nullable types of a method marked by `@NullMarked`,
 * combined with the own ones, see [EffectiveJavaNullabilities]: a return type not nullable if any of them is,
 * but a platform type when annotated nullable, overriding a not nullable one, and a parameter of the one they agree on,
 * or else a platform type, like `String?` of a parameter annotated not nullable, overriding a nullable one.
 */
internal fun javaNullabilityOf(method: Method): JavaNullability? = reflectedValue(default = null) {
    val declaring = method.declaringClass
    // the types of a Kotlin class are told by its metadata, its JVM parameters including its context parameters, and its receiver
    if (declaring.isJdkClass || declaring.isAnnotationPresent(Metadata::class.java)) return@reflectedValue null
    effectiveJavaNullabilities.get(declaring).of(method)
}

/**
 * Whether the nullability of a type of the Java [method] is told, of the type of the value [parameter] at the position,
 * or of its return type, when `null`, also of the types nested in it, by their type paths of the class file, see [nestedType],
 * but the bound of a wildcard, which the path of the type already tells, the empty one of the type itself:
 * a primitive type, a type its annotations tell, see [javaNullabilityOf], also the ones of the methods it overrides,
 * or one marked by `@NullMarked`, unlike a platform type of Java, which is of either nullability,
 * like the `String!` of both `String` and `String?`.
 */
internal fun javaNullabilityTold(method: Method, parameter: Int?): (path: String) -> Boolean {
    val position = parameter ?: RETURN_TYPE
    val nullability = javaNullabilityOf(method)
    val isPrimitive = reflectedValue(default = false) {
        (if (parameter == null) method.returnType else method.parameterTypes.getOrNull(parameter))?.isPrimitive == true
    }
    val nested by lazy(LazyThreadSafetyMode.NONE) {
        nullability?.nested?.get(position).orEmpty().keys.mapTo(HashSet()) { it.replace("*", "") }
    }
    return { path ->
        when {
            path.isEmpty() -> isPrimitive ||
                (nullability != null && (nullability.types[position] != null || nullability.isMarkedNotNull(position)))
            nullability == null -> false
            else -> nullability.isNullMarked || path in nested
        }
    }
}

/**
 * The nullabilities of the methods of a class, also the inherited ones, see [javaNullabilityOf], each computed once, when needed.
 */
private class EffectiveJavaNullabilities(type: Class<*>) {

    private val declared = javaNullabilities.get(type)

    private val nullMarking by lazy(LazyThreadSafetyMode.PUBLICATION) { nullMarking(type) }

    private val nullabilities = ConcurrentHashMap<String, Optional<JavaNullability>>()

    fun of(method: Method): JavaNullability? {
        val key = method.name + AsmType.getMethodDescriptor(method)
        return nullabilities.computeIfAbsent(key) { Optional.ofNullable(compute(method, key)) }.getOrNull()
    }

    private fun compute(method: Method, key: String): JavaNullability? {
        val own = declared.methods[key]
        val ownNullability = own?.nullability
        val marking = own?.isNullMarked ?: nullMarking
        val isNullMarked = marking == true
        // a method marked by @NullUnmarked, of its own, or by its class, an outer class, or its package, inherits no annotation,
        // like one annotated, unlike one marked by neither
        val overriddenMethods = if (marking == false) emptyList() else directlyOverriddenJavaMethods(method)
        // the type paths of the type variables of the classes of the overridden methods given a type argument annotated nullable,
        // by the methods, and the positions of their types, see nullableTypeArgumentPaths
        val nullableTypeArguments = overriddenMethods.associateWith { nullableTypeArgumentPaths(method.declaringClass, it) }
        val inherited = overriddenMethods.mapNotNull { overriddenMethod ->
            (javaNullabilityOf(overriddenMethod) ?: NO_JAVA_NULLABILITY.takeIf { nullableTypeArguments.getValue(overriddenMethod).isNotEmpty() })
                ?.let { overriddenMethod to it }
        }
        if (ownNullability == null && inherited.isEmpty() && !isNullMarked) return null
        val typeVariables = typeVariablePositions(method)
        val types = HashMap<Int, Boolean>()
        val platform = HashSet<Int>()
        val inheritedMarks = HashSet<Int>()
        val asGiven = HashSet<Int>()
        // the own annotation, or else the mark, but of a type variable, which it keeps as given, like T,
        // combined with the ones of the overridden methods like the compiler does: of the return type, the not nullable one,
        // unless annotated nullable, overriding a not nullable one, which is a platform type then,
        // and of a parameter, the one they all agree on, or else a platform type, which the compiler lets take null
        (listOf(RETURN_TYPE) + method.parameterTypes.indices).forEach { position ->
            val annotated = ownNullability?.types?.get(position)
            val ownType = annotated ?: false.takeIf { isNullMarked && position !in typeVariables }
            val overridden = inherited.mapNotNullTo(HashSet()) { (overriddenMethod, nullability) ->
                nullability.types[position] ?: if (position in nullability.inheritedMarks) {
                    inheritedMark(method, position, overriddenMethod, typeVariables)
                } else {
                    // a type variable of a class not marked, given a type argument annotated nullable
                    true.takeIf { position !in typeVariables && "" in nullableTypeArguments.getValue(overriddenMethod)[position].orEmpty() }
                }
            }
            val nullability = if (position == RETURN_TYPE) {
                val fromOverridden = if (false in overridden) false else overridden.singleOrNull()
                if (fromOverridden == false && ownType == true) null else ownType ?: fromOverridden
            } else {
                (overridden + listOfNotNull(ownType)).singleOrNull()
            }
            when {
                nullability != null -> types[position] = nullability
                // a type variable of the class, given for the type variable of a marked class of an overridden method,
                // which the compiler keeps as given, like the X of take(X) of `Mid<X> extends Base<X>`
                !isNullMarked -> if (annotated == null && position != RETURN_TYPE && typeVariables[position] == false &&
                    isClassTypeVariable(method, position) && inherited.any { position in it.second.inheritedMarks }
                ) {
                    asGiven += position
                }
                // where the own annotation, or the mark, and the overridden methods disagree
                annotated != null || overridden.isNotEmpty() -> platform += position
                // a type variable of the method itself, which only a mark of its class keeps as given, see givenTypeVariableNames,
                // unlike the mark of the method, like the T of `@NullMarked <T> void take(T t)`, so that take<String>(null) compiles
                typeVariables[position] == false && nullMarking != true && isMethodTypeVariable(method, position) -> platform += position
                // a type variable of a class marked by @NullMarked, of a bound not nullable, unlike one of the method,
                // is not nullable in the overrides
                typeVariables[position] == true -> inheritedMarks += position
            }
        }
        val nested = HashMap<Int, MutableMap<String, Boolean>>()
        fun mergeNested(nullability: JavaNullability) = nullability.nested.forEach { (position, paths) ->
            val positionNested = nested.getOrPut(position) { HashMap() }
            paths.forEach { (path, isNullable) -> positionNested.putIfAbsent(path, isNullable) }
        }
        // the own annotations of the nested types first, then the inherited ones, unless marked by @NullMarked,
        // also of the type arguments annotated nullable given for the type variables of the classes of the overridden methods,
        // like the `String?` of `List<String?>` of a `List<String> list()` overriding the `List<T> list()` of `Base<@Nullable String>`
        ownNullability?.let(::mergeNested)
        if (!isNullMarked) {
            inherited.forEach { mergeNested(it.second) }
            nullableTypeArguments.values.forEach { positions ->
                positions.forEach { (position, paths) ->
                    val positionNested = nested.getOrPut(position) { HashMap() }
                    paths.forEach { path -> if (path.isNotEmpty()) positionNested.putIfAbsent(path, true) }
                }
            }
        }
        return JavaNullability(types, nested, isNullMarked, platform, inheritedMarks, ownNullability?.bounds.orEmpty(), asGiven)
    }

    private fun isClassTypeVariable(method: Method, position: Int): Boolean = reflectedValue(default = false) {
        (method.genericParameterTypes.getOrNull(position) as? TypeVariable<*>)?.genericDeclaration is Class<*>
    }

    private fun isMethodTypeVariable(method: Method, position: Int): Boolean = reflectedValue(default = false) {
        val type = if (position == RETURN_TYPE) method.genericReturnType else method.genericParameterTypes.getOrNull(position)
        (type as? TypeVariable<*>)?.genericDeclaration is Method
    }

}

/**
 * The positions of the types of the [method] which are type variables, whether the overrides inherit them as not nullable,
 * see [JavaNullability.inheritedMarks]: `true` of one of a class marked by `@NullMarked`, by itself, an outer class, or its package,
 * see [nullMarking], but of a bound annotated nullable, see [JavaClassNullability.nullableBounds],
 * like `N` of `N extends @Nullable Object`, and `false` of one of the method itself, or of a class not marked,
 * even if the method is, like the compiler does.
 */
private fun typeVariablePositions(method: Method): Map<Int, Boolean> = reflectedValue(default = emptyMap()) {
    val positions = HashMap<Int, Boolean>()
    fun record(position: Int, type: Type) {
        if (type !is TypeVariable<*>) return
        val declaration = type.genericDeclaration
        positions[position] = declaration is Class<*> && nullMarking(declaration) == true &&
            declaration.typeParameters.indexOf(type) !in javaNullabilities.get(declaration).nullableBounds
    }
    record(RETURN_TYPE, method.genericReturnType)
    method.genericParameterTypes.forEachIndexed(::record)
    positions
}

/**
 * The methods of Java classes which the [method] overrides directly, see [overriddenJavaMethods], whose nullabilities it inherits,
 * see [javaNullabilityOf], leaving out the ones overridden by another one, which tells their nullability already,
 * also by telling none, like one marked by `@NullUnmarked`, while a method of a Kotlin class, telling none, stops none of them.
 */
private fun directlyOverriddenJavaMethods(method: Method): List<Method> {
    val overridden = overriddenJavaMethods(method).filter { !it.declaringClass.isKotlinClass }
    return overridden.filter { candidate ->
        overridden.none { other ->
            other.declaringClass != candidate.declaringClass && candidate.declaringClass.isAssignableFrom(other.declaringClass)
        }
    }
}

// the nullability of a method telling none by itself, whose types the type arguments of its class tell, see nullableTypeArgumentPaths
private val NO_JAVA_NULLABILITY = JavaNullability(emptyMap(), emptyMap(), isNullMarked = false)

/**
 * The type paths of the class file, see [nestedType], of the type variables of the class of the [overridden] method,
 * by the positions of its types, the return type at [RETURN_TYPE], which the class [from], overriding the method,
 * gives a type argument annotated nullable, see [typeArgumentNullability], like the empty path of the `T` of `T get()`,
 * and `0;` of the one of `List<T> list()`, of `Base<T>`, for a class extending `Base<@Nullable String>`,
 * so that the compiler sees the `String get()` overriding it return `String?`, and its `List<String> list()` a `List<String?>`.
 */
private fun nullableTypeArgumentPaths(from: Class<*>, overridden: Method): Map<Int, Set<String>> = reflectedValue(default = emptyMap()) {
    val target = overridden.declaringClass
    if (target.typeParameters.isEmpty()) return@reflectedValue emptyMap()
    val nullable = target.typeParameters.indices.filterTo(HashSet()) { typeArgumentNullability(from, target, it) == true }
    if (nullable.isEmpty()) return@reflectedValue emptyMap()
    val paths = HashMap<Int, MutableSet<String>>()
    fun visit(position: Int, type: Type, path: String) {
        when (type) {
            is TypeVariable<*> -> if (type.genericDeclaration == target && target.typeParameters.indexOf(type) in nullable) {
                paths.getOrPut(position) { HashSet() } += path
            }
            // but of an inner class, whose type path tells also the outer ones
            is ParameterizedType -> if (type.ownerType !is ParameterizedType) {
                type.actualTypeArguments.forEachIndexed { index, argument -> visit(position, argument, "$path$index;") }
            }
            is GenericArrayType -> visit(position, type.genericComponentType, "$path[")
            is WildcardType -> (type.lowerBounds.firstOrNull() ?: type.upperBounds.firstOrNull())?.let { visit(position, it, "$path*") }
        }
    }
    visit(RETURN_TYPE, overridden.genericReturnType, "")
    overridden.genericParameterTypes.forEachIndexed { position, type -> visit(position, type, "") }
    paths
}

/**
 * The nullability which the type at the [position] of the [method], overriding the [overridden] one,
 * whose class type variable there the mark keeps as given, see [JavaNullability.inheritedMarks], inherits:
 * not nullable, `false`, or nullable, `true`, when the class of the [method] gives the type variable a type argument
 * annotated nullable, like `Base<@Nullable String>`, see [typeArgumentNullability],
 * or `null`, none, when it is a type variable itself, which the compiler keeps as given, like `X` of `Sub<X> extends Base<X>`,
 * or the type argument passes through the type variable of a class between them, not marked, like `Mid<String>`
 * of `Mid<X> extends Base<X>`, whose `X!` the compiler inherits, a platform type.
 */
private fun inheritedMark(method: Method, position: Int, overridden: Method, typeVariables: Map<Int, Boolean>): Boolean? {
    if (position in typeVariables) return null
    return reflectedValue(default = false) {
        val type = if (position == RETURN_TYPE) overridden.genericReturnType else overridden.genericParameterTypes.getOrNull(position)
        val typeVariable = type as? TypeVariable<*> ?: return@reflectedValue false
        val target = typeVariable.genericDeclaration as? Class<*> ?: return@reflectedValue false
        typeArgumentNullability(method.declaringClass, target, target.typeParameters.indexOf(typeVariable))
    }
}

/**
 * The nullability of the type argument a supertype of the class [from] gives the type parameter at the [index] of the [target] class,
 * nullable, `true`, when annotated nullable, see [JavaClassNullability.nullableArguments],
 * like the `@Nullable String` of `Base<@Nullable String>`, also through the type variable of a class between them,
 * like `Mid<@Nullable String>` of `Mid<X> extends Base<X>`, or else not nullable, `false`, as the mark of the [target] tells,
 * but a platform type, `null`, when it passes through a type variable of a class between them not marked by `@NullMarked`,
 * which it takes as `X!`, the [isThroughTypeVariable].
 */
private fun typeArgumentNullability(from: Class<*>, target: Class<*>, index: Int, isThroughTypeVariable: Boolean = false): Boolean? {
    val untold = if (isThroughTypeVariable) null else false
    if (from == target || index < 0) return untold
    val pending = ArrayDeque(listOf(from))
    val visited = HashSet<Class<*>>()
    while (pending.isNotEmpty()) {
        val type = pending.removeFirst()
        if (!visited.add(type)) continue
        // by the indices of the supertypes in the class file, the superclass at -1, see TypeReference.getSuperTypeIndex
        val supertypes = listOfNotNull(type.genericSuperclass?.let { -1 to it }) + type.genericInterfaces.withIndex().map { it.index to it.value }
        for ((superTypeIndex, supertype) in supertypes) {
            val raw = ((supertype as? ParameterizedType)?.rawType ?: supertype) as? Class<*> ?: continue
            if (raw != target) {
                if (target.isAssignableFrom(raw)) pending += raw
                continue
            }
            if (index in javaNullabilities.get(type).nullableArguments[superTypeIndex].orEmpty()) return true
            val argument = (supertype as? ParameterizedType)?.actualTypeArguments?.getOrNull(index) as? TypeVariable<*>
                ?: return untold
            val owner = argument.genericDeclaration as? Class<*> ?: return untold
            val ownerIndex = owner.typeParameters.indexOf(argument)
            // unless the class between them is marked, keeping its own type variable as given, see typeVariablePositions
            val isMarked = nullMarking(owner) == true && ownerIndex !in javaNullabilities.get(owner).nullableBounds
            return typeArgumentNullability(from, owner, ownerIndex, isThroughTypeVariable = isThroughTypeVariable || !isMarked)
        }
    }
    return untold
}

/**
 * The nullability of the value parameters of the [method], of a Java class, as inherited by the Java class [type]
 * not declaring it again, by their positions, where it differs from the one the [method] tells, see [javaNullabilityOf]:
 * the compiler enhances the method a Java class inherits by the ones of its other supertypes of the same JVM signature,
 * like one overriding them, so that a value parameter of a platform type takes the nullability the other ones agree on,
 * like the `String` of the `bar(@NotNull String)` of an interface the `bar(String)` of the superclass, for a class
 * extending the one, and implementing the other, also for its subclasses, see [JoinedJavaMethod].
 * None is told when the [type] inherits another method in its place, or a method of a Kotlin, or a JDK, class next to it,
 * or through a Kotlin class joining the methods itself, which enhances none of them.
 */
internal fun joinedParameterNullability(type: Class<*>, method: Method): Map<Int, Boolean> = reflectedValue(default = emptyMap()) {
    if (type.isJdkClass || type.isKotlinClass || type == method.declaringClass) return@reflectedValue emptyMap()
    val joined = joinedJavaMethod(type, method.name + AsmType.getMethodDescriptor(method))
    if (joined == null || joined.method != method || joined.isOpaque) return@reflectedValue emptyMap()
    val own = declaredParameterNullability(method)
    joined.parameters.filter { (position, isNullable) -> own[position] != isNullable }
}

/**
 * The [method] of a Java class as a class inherits it, or declares it, see [joinedParameterNullability],
 * with the nullability of its value parameters, the [parameters], by their positions, none of a platform type,
 * or [isOpaque], when not told, like when a method of a Kotlin class, or of a JDK class, is one of the methods joined.
 */
private class JoinedJavaMethod(val method: Method, val parameters: Map<Int, Boolean>, val isOpaque: Boolean = false)

// the nullability the method tells of its value parameters of reference types, by their positions, see JoinedJavaMethod
private fun declaredParameterNullability(method: Method): Map<Int, Boolean> {
    val nullability = javaNullabilityOf(method) ?: return emptyMap()
    return buildMap {
        method.parameterTypes.forEachIndexed { position, type ->
            if (type.isPrimitive) return@forEachIndexed
            (nullability.types[position] ?: false.takeIf { nullability.isMarkedNotNull(position) })?.let { put(position, it) }
        }
    }
}

/**
 * The method of the [key], its name and its JVM descriptor, as the [type] declares it, or inherits it, see [JoinedJavaMethod]:
 * of the methods its direct supertypes contribute, the superclass first, the compiler takes the first one,
 * and where it tells no nullability of a value parameter, the one the other ones agree on, if any tells it.
 */
private fun joinedJavaMethod(type: Class<*>, key: String): JoinedJavaMethod? =
    joinedJavaMethods.get(type).computeIfAbsent(key) {
        Optional.ofNullable(reflectedValue(default = null) { computeJoinedJavaMethod(type, key) })
    }.getOrNull()

private fun computeJoinedJavaMethod(type: Class<*>, key: String): JoinedJavaMethod? {
    val name = key.substringBefore('(')
    val declared = type.declaredMethods.firstOrNull { method ->
        method.name == name && !Modifier.isStatic(method.modifiers) && !Modifier.isPrivate(method.modifiers) &&
            name + AsmType.getMethodDescriptor(method) == key
    }
    if (declared != null) {
        // the types of a Kotlin member are told by its metadata, the ones of a JDK method might be enhanced,
        // and a bridge stands for a method of another JVM signature
        val isOpaque = type.isJdkClass || type.isKotlinClass || declared.isSynthetic
        return JoinedJavaMethod(declared, if (isOpaque) emptyMap() else declaredParameterNullability(declared), isOpaque)
    }
    val contributions = (listOfNotNull(type.superclass) + type.interfaces).mapNotNull { joinedJavaMethod(it, key) }
    val picked = contributions.firstOrNull() ?: return null
    val others = contributions.drop(1).filter { it.method != picked.method }
    if (picked.isOpaque || others.isEmpty()) return picked
    // a Kotlin class joins the methods of its supertypes otherwise, enhancing none of them
    if (type.isKotlinClass) return JoinedJavaMethod(picked.method, picked.parameters, isOpaque = true)
    if (others.any { it.isOpaque }) return JoinedJavaMethod(picked.method, picked.parameters, isOpaque = true)
    val parameters = HashMap(picked.parameters)
    picked.method.parameterTypes.forEachIndexed { position, parameterType ->
        if (parameterType.isPrimitive || position in parameters) return@forEachIndexed
        others.mapNotNullTo(HashSet()) { it.parameters[position] }.singleOrNull()?.let { parameters[position] = it }
    }
    return JoinedJavaMethod(picked.method, parameters)
}

private val joinedJavaMethods = object : ClassValue<ConcurrentHashMap<String, Optional<JoinedJavaMethod>>>() {
    override fun computeValue(type: Class<*>): ConcurrentHashMap<String, Optional<JoinedJavaMethod>> = ConcurrentHashMap()
}

private val effectiveJavaNullabilities = object : ClassValue<EffectiveJavaNullabilities>() {
    override fun computeValue(type: Class<*>): EffectiveJavaNullabilities = EffectiveJavaNullabilities(type)
}

/**
 * The methods of the Java classes of the user code which the [method] overrides, see [javaNullabilityOf],
 * of the supertypes of its class, nearest first, the superclasses before the interfaces,
 * told by the methods of the supertypes, see [inheritedMethods], computed once per class.
 */
private fun overriddenJavaMethods(method: Method): List<Method> {
    val inherited = inheritedMethods.get(method.declaringClass)[method.name] ?: return emptyList()
    val descriptors = jvmDescriptorsOf(method)
    return inherited.filter {
        !it.isSynthetic && !it.declaringClass.isJdkClass && AsmType.getMethodDescriptor(it) in descriptors
    }
}

/**
 * The JVM descriptors of the [method], and of the bridges javac generates for it, calling it, like `resolve(Object)` of `resolve(String)`,
 * not of an overload, like `resolve(Integer)`, which a bridge `resolve(Object)` might take as well,
 * or else, when the class file cannot be read, of the bridges of the parameter and return types it might call,
 * the JVM methods of the supertypes it overrides.
 */
private fun jvmDescriptorsOf(method: Method): Set<String> {
    val declaring = method.declaringClass
    val descriptor = AsmType.getMethodDescriptor(method)
    val bridges = javaNullabilities.get(declaring).bridges
    return if (bridges != null) {
        bridges.filterValues { it == method.name + descriptor }.keys.mapTo(hashSetOf(descriptor)) { it.removePrefix(method.name) }
    } else {
        val parameterTypes = method.parameterTypes
        declaring.declaredMethods.filter { bridge ->
            bridge.isBridge && bridge.name == method.name && bridge.parameterCount == parameterTypes.size &&
                bridge.parameterTypes.indices.all { bridge.parameterTypes[it].isAssignableFrom(parameterTypes[it]) } &&
                bridge.returnType.isAssignableFrom(method.returnType)
        }.mapTo(hashSetOf(descriptor)) { AsmType.getMethodDescriptor(it) }
    }
}

/**
 * Whether the types not annotated of the Java [type] are not nullable, `true`, as the compiler reads `@NullMarked` of JSpecify,
 * or of platform types, `false`, of `@NullUnmarked`, inheriting no annotation of the methods they override, see [javaNullabilityOf],
 * as the class itself, or the nearest one of its outer classes, or its package, tells it, see [JavaClassNullability.isNullMarked],
 * or `null` if none does, while a method might tell otherwise, see [JavaMethodNullability.isNullMarked].
 */
private fun nullMarking(type: Class<*>): Boolean? = reflectedValue(default = null) {
    generateSequence(type) { it.enclosingClass }.firstNotNullOfOrNull { javaNullabilities.get(it).isNullMarked }
        ?: type.`package`?.let { javaPackage ->
            packageNullMarkings.getOrPut(javaPackage) { Optional.ofNullable(packageNullMarking(type.classLoader, javaPackage.name)) }
                .getOrNull()
        }
}

/**
 * Whether the package of the [name], of the [classLoader], is marked by `@NullMarked`, or by `@NullUnmarked`, see [nullMarking],
 * as told by the class file of its `package-info`, if any.
 */
private fun packageNullMarking(classLoader: ClassLoader?, name: String): Boolean? =
    if (name.isEmpty()) null else readJavaNullabilities(classLoader, "$name.package-info")?.isNullMarked

// the packages read once each, see packageNullMarking, weakly, like their class loaders, which keep them
private val packageNullMarkings: MutableMap<Package, Optional<Boolean>> = Collections.synchronizedMap(WeakHashMap())

/**
 * The nullability annotations of a Java class, read from its class file, see [javaNullabilityOf]:
 * whether `@NullMarked`, `true`, or `@NullUnmarked`, `false`, tells the types not annotated of its members, see [nullMarking],
 * the [methods], by their names and JVM descriptors, and the methods its [bridges] call, by the names and the JVM descriptors of both,
 * like `resolve(Ljava/lang/String;)…` of `resolve(Ljava/lang/Object;)…`, see [overriddenJavaMethods], or `null` if not read,
 * the indices of its type parameters of the [nullableBounds], annotated nullable, like `N extends @Nullable Object`,
 * and the indices of the type arguments of its supertypes annotated nullable, the [nullableArguments],
 * by the indices of the supertypes in the class file, the superclass at `-1`, like `Base<@Nullable String>`,
 * and the nullability of all the annotated type arguments of its supertypes, also the nested ones, the [supertypeArguments],
 * by the indices of the supertypes, and their type paths, see [nestedType], like `0;0;` of `Base<List<@Nullable String>>`,
 * and all of its methods by the order of their declarations, the [methodOrder], see [javaMethodOrder],
 * and the nullability of the annotated types nested in the bounds of the type parameters of its methods, the [nestedBounds],
 * by the names and JVM descriptors of the methods, the indices of the type parameter, and of its bound, in the class file,
 * and their type paths, like `0;` of `T extends List<@NonNull E>`, see [javaBounds],
 * and the type paths of the wildcards bounded by `Object` in the types of its methods, the [objectWildcards],
 * by the names and JVM descriptors of the methods, and the positions of the types, see [javaObjectWildcardPaths].
 */
private class JavaClassNullability(
    val isNullMarked: Boolean?,
    val methods: Map<String, JavaMethodNullability>,
    val bridges: Map<String, String>? = null,
    val nullableBounds: Set<Int> = emptySet(),
    val nullableArguments: Map<Int, Set<Int>> = emptyMap(),
    val supertypeArguments: Map<Int, Map<String, Boolean>> = emptyMap(),
    val methodOrder: Map<String, Int> = emptyMap(),
    val nestedBounds: Map<String, Map<Pair<Int, Int>, Map<String, Boolean>>> = emptyMap(),
    val objectWildcards: Map<String, Map<Int, Set<String>>> = emptyMap()
)

/**
 * The nullability annotations of a Java method, see [JavaClassNullability], of its types, the [nullability], if annotated,
 * and whether `@NullMarked`, or `@NullUnmarked`, marks it, see [nullMarking].
 */
private class JavaMethodNullability(val nullability: JavaNullability?, val isNullMarked: Boolean?)

/**
 * The nullability annotations of the classes, read once per class, see [JavaClassNullability].
 */
private val javaNullabilities = object : ClassValue<JavaClassNullability>() {
    override fun computeValue(type: Class<*>): JavaClassNullability =
        reflectedValue(default = null) { readJavaNullabilities(type.classLoader, type.name) } ?: JavaClassNullability(null, emptyMap())
}

// the position of the return type among the annotated types of a method, see readJavaNullabilities
private const val RETURN_TYPE = -1

// the type path of the element of an array, see nestedType
private const val ARRAY_ELEMENT = "["

// the annotations of JSpecify marking the types not annotated as not nullable, or not, see isNullMarked
private const val NULL_MARKED = "Lorg/jspecify/annotations/NullMarked;"

private const val NULL_UNMARKED = "Lorg/jspecify/annotations/NullUnmarked;"

private fun nullMarking(annotation: String): Boolean? = when (annotation) {
    NULL_MARKED -> true
    NULL_UNMARKED -> false
    else -> null
}

private fun readJavaNullabilities(classLoader: ClassLoader?, binaryName: String): JavaClassNullability? {
    val bytes = (classLoader ?: ClassLoader.getSystemClassLoader()).readClassBytes(binaryName) ?: return null
    val nullabilities = HashMap<String, JavaMethodNullability>()
    var isClassNullMarked: Boolean? = null
    val nullableBounds = HashSet<Int>()
    val nullableArguments = HashMap<Int, MutableSet<Int>>()
    val supertypeArguments = HashMap<Int, MutableMap<String, Boolean>>()
    val methodOrder = HashMap<String, Int>()
    val nestedBounds = HashMap<String, MutableMap<Pair<Int, Int>, MutableMap<String, Boolean>>>()
    val objectWildcards = HashMap<String, Map<Int, Set<String>>>()
    var hasBridges = false
    // also of a class file too new for ASM, like of a class of a JDK newer than it knows
    val reader = classReader(bytes)
    reader.accept(object : ClassVisitor(Opcodes.ASM9) {

        override fun visitAnnotation(annotation: String, visible: Boolean): AnnotationVisitor? {
            nullMarking(annotation)?.let { isClassNullMarked = it }
            return null
        }

        override fun visitTypeAnnotation(typeRef: Int, typePath: TypePath?, annotation: String, visible: Boolean): AnnotationVisitor? {
            val reference = TypeReference(typeRef)
            // a type argument of a supertype, also a nested one, see enhanceSupertypeArguments,
            // but javax.annotation.Nonnull, told by its `when`, see NOT_NULL_ANNOTATIONS
            if (reference.sort == TypeReference.CLASS_EXTENDS && typePath != null && annotation != JSR305_NONNULL) {
                val isNullable = if (annotation in NULLABLE_ANNOTATIONS) true else if (annotation in NOT_NULL_ANNOTATIONS) false else null
                if (isNullable != null) supertypeArguments.getOrPut(reference.superTypeIndex) { HashMap() }[typePath.toString()] = isNullable
            }
            if (annotation !in NULLABLE_ANNOTATIONS) return null
            if (reference.sort == TypeReference.CLASS_TYPE_PARAMETER_BOUND && typePath == null) {
                nullableBounds += reference.typeParameterIndex
            }
            // a type argument of a supertype itself, like `0;`, see typeArgumentNullability
            val argument = typePath?.toString()?.takeIf { it.endsWith(';') }?.dropLast(1)?.toIntOrNull()
            if (reference.sort == TypeReference.CLASS_EXTENDS && argument != null) {
                nullableArguments.getOrPut(reference.superTypeIndex) { HashSet() } += argument
            }
            return null
        }

        override fun visitMethod(
            access: Int,
            name: String,
            descriptor: String,
            signature: String?,
            exceptions: Array<out String>?
        ): MethodVisitor = object : MethodVisitor(Opcodes.ASM9) {
            // by the positions of the types, the return type first, see RETURN_TYPE, and the descriptors of their annotations
            val declared = HashMap<Int, Boolean>()
            val declaredAnnotations = HashMap<Int, String>()
            // by the positions of the types, and their type paths, see nestedType, the empty one of the type itself
            val typeUses = HashMap<Pair<Int, String>, Boolean>()
            val typeUseAnnotations = HashMap<Int, MutableSet<String>>()
            // by the indices of the type parameters, and of their bounds, see JavaNullability.bounds
            val bounds = HashMap<Pair<Int, Int>, Boolean>()
            var isNullMarked: Boolean? = null

            init {
                if (access and Opcodes.ACC_BRIDGE != 0) hasBridges = true
                methodOrder.putIfAbsent(name + descriptor, methodOrder.size)
                if (signature != null && "+Ljava/lang/Object;" in signature) {
                    objectWildcardPaths(signature).takeIf { it.isNotEmpty() }?.let { objectWildcards[name + descriptor] = it }
                }
            }

            // the nullability told by the annotation, of the javax.annotation.Nonnull told when its `when` is read
            fun <K> record(key: K, annotation: String, nullabilities: MutableMap<K, Boolean>): AnnotationVisitor? {
                val isNullable = when (annotation) {
                    in NULLABLE_ANNOTATIONS -> true
                    in NOT_NULL_ANNOTATIONS -> false
                    else -> return null
                }
                // the one recorded before, restored when javax.annotation.Nonnull tells nothing, of an UNKNOWN `when`
                val previous = nullabilities[key]
                nullabilities[key] = isNullable
                if (annotation != JSR305_NONNULL) return null
                return object : AnnotationVisitor(Opcodes.ASM9) {
                    override fun visitEnum(name: String?, descriptor: String?, value: String?) {
                        if (name != "when") return
                        when (value) {
                            "ALWAYS" -> {}
                            // nullable, like the compiler reads it
                            "MAYBE", "NEVER" -> nullabilities[key] = true
                            else -> if (previous != null) nullabilities[key] = previous else nullabilities.remove(key)
                        }
                    }
                }
            }

            fun recordDeclared(position: Int, annotation: String): AnnotationVisitor? {
                if (annotation in NULLABLE_ANNOTATIONS || annotation in NOT_NULL_ANNOTATIONS) declaredAnnotations[position] = annotation
                return record(position, annotation, declared)
            }

            override fun visitAnnotation(annotation: String, visible: Boolean): AnnotationVisitor? {
                nullMarking(annotation)?.let { isNullMarked = it }
                return recordDeclared(RETURN_TYPE, annotation)
            }

            override fun visitParameterAnnotation(parameter: Int, annotation: String, visible: Boolean): AnnotationVisitor? =
                recordDeclared(parameter, annotation)

            override fun visitTypeAnnotation(typeRef: Int, typePath: TypePath?, annotation: String, visible: Boolean): AnnotationVisitor? {
                val reference = TypeReference(typeRef)
                if (reference.sort == TypeReference.METHOD_TYPE_PARAMETER_BOUND) {
                    val bound = reference.typeParameterIndex to reference.typeParameterBoundIndex
                    if (typePath == null) return record(bound, annotation, bounds)
                    // nested in the bound, but javax.annotation.Nonnull, told by its `when`
                    if (annotation != JSR305_NONNULL) {
                        val paths = nestedBounds.getOrPut(name + descriptor) { HashMap() }.getOrPut(bound) { HashMap() }
                        record(typePath.toString().replace("*", ""), annotation, paths)
                    }
                    return null
                }
                val position = when (reference.sort) {
                    TypeReference.METHOD_RETURN -> RETURN_TYPE
                    TypeReference.METHOD_FORMAL_PARAMETER -> reference.formalParameterIndex
                    else -> return null
                }
                val path = typePath?.toString().orEmpty()
                // where javac writes the type annotation of an annotation of both targets, see visitEnd:
                // the type itself, or the element of an array, like the String of `@Nullable String[]`
                if (path.all { it == '[' }) typeUseAnnotations.getOrPut(position) { HashSet() } += annotation
                return record(position to path, annotation, typeUses)
            }

            override fun visitEnd() {
                val types = HashMap<Int, Boolean>()
                declared.forEach { (position, isNullable) ->
                    if (typeUseAnnotations[position]?.contains(declaredAnnotations[position]) != true) types[position] = isNullable
                }
                val nested = HashMap<Int, MutableMap<String, Boolean>>()
                typeUses.forEach { (key, isNullable) ->
                    val (position, path) = key
                    if (path.isEmpty()) types[position] = isNullable else nested.getOrPut(position) { HashMap() }[path] = isNullable
                }
                val boundsByTypeParameter = HashMap<Int, MutableMap<Int, Boolean>>()
                bounds.forEach { (key, isNullable) -> boundsByTypeParameter.getOrPut(key.first) { HashMap() }[key.second] = isNullable }
                val isAnnotated = types.isNotEmpty() || nested.isNotEmpty() || bounds.isNotEmpty()
                if (!isAnnotated && isNullMarked == null) return
                val nullability = if (!isAnnotated) null else {
                    JavaNullability(types, nested, isNullMarked = false, bounds = boundsByTypeParameter)
                }
                nullabilities[name + descriptor] = JavaMethodNullability(nullability, isNullMarked)
            }
        }
    }, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    val bridges = if (!hasBridges) emptyMap() else reflectedValue(default = null) { readJavaBridges(reader) }
    return JavaClassNullability(
        isClassNullMarked, nullabilities, bridges, nullableBounds, nullableArguments, supertypeArguments, methodOrder, nestedBounds,
        objectWildcards
    )
}

/**
 * The type paths of the wildcards bounded by `Object`, like `? extends Object`, in the types of the method of the [signature],
 * by their positions, see [RETURN_TYPE], like `0;` of `List<? extends Object>`, of the type arguments, and `[` of the elements
 * of arrays, see [nestedType], which the reflection tells apart from the star projection `?` no more than kotlin-reflect.
 */
private fun objectWildcardPaths(signature: String): Map<Int, Set<String>> {
    val paths = HashMap<Int, MutableSet<String>>()
    val ignored = object : SignatureVisitor(Opcodes.ASM9) {}
    open class TypeCollector(val position: Int, val path: String) : SignatureVisitor(Opcodes.ASM9) {
        private var argument = 0
        // the type arguments of an outer class, not told by the type path, see nestedType
        private var isInner = false
        override fun visitArrayType(): SignatureVisitor = TypeCollector(position, path + ARRAY_ELEMENT)
        override fun visitInnerClassType(name: String) {
            isInner = true
        }
        override fun visitTypeArgument() {
            argument++
        }
        override fun visitTypeArgument(wildcard: Char): SignatureVisitor {
            if (isInner) return ignored
            val argumentPath = "$path$argument;"
            argument++
            return if (wildcard != SignatureVisitor.EXTENDS) TypeCollector(position, argumentPath) else {
                object : TypeCollector(position, argumentPath) {
                    override fun visitClassType(name: String) {
                        if (name == "java/lang/Object") paths.getOrPut(position) { HashSet() } += argumentPath
                    }
                }
            }
        }
    }
    var parameter = 0
    SignatureReader(signature).accept(object : SignatureVisitor(Opcodes.ASM9) {
        override fun visitClassBound(): SignatureVisitor = ignored
        override fun visitInterfaceBound(): SignatureVisitor = ignored
        override fun visitExceptionType(): SignatureVisitor = ignored
        override fun visitParameterType(): SignatureVisitor = TypeCollector(parameter++, "")
        override fun visitReturnType(): SignatureVisitor = TypeCollector(RETURN_TYPE, "")
    })
    return paths
}

/**
 * The type paths of the wildcards bounded by `Object` of the type of the value [parameter] at the position, or of the return type,
 * when `null`, of the Java [method], see [objectWildcardPaths], which stand for `out Any` when not nullable,
 * like by `@NullMarked`, unlike a star projection, the `out Any?`, but the ones annotated nullable, like `? extends @Nullable Object`.
 */
internal fun javaObjectWildcardPaths(method: Method, parameter: Int?): Set<String> = reflectedValue(default = emptySet()) {
    val position = parameter ?: RETURN_TYPE
    val paths = javaNullabilities.get(method.declaringClass).objectWildcards[method.name + AsmType.getMethodDescriptor(method)]
        ?.get(position) ?: return@reflectedValue emptySet()
    val nullable = javaNullabilityOf(method)?.nested?.get(position).orEmpty().filterValues { it }.keys.mapTo(HashSet()) { it.replace("*", "") }
    paths - nullable
}

/**
 * The methods the bridges of the class of the [reader] call, see [JavaClassNullability.bridges], read in a pass of their own,
 * the only one reading the code, so that a class file whose code cannot be read still tells its annotations.
 */
private fun readJavaBridges(reader: ClassReader): Map<String, String> {
    val bridges = HashMap<String, String>()
    val owner = reader.className
    reader.accept(object : ClassVisitor(Opcodes.ASM9) {
        override fun visitMethod(
            access: Int,
            name: String,
            descriptor: String,
            signature: String?,
            exceptions: Array<out String>?
        ): MethodVisitor? = if (access and Opcodes.ACC_BRIDGE == 0) null else object : MethodVisitor(Opcodes.ASM9) {
            override fun visitMethodInsn(opcode: Int, insnOwner: String, insnName: String, insnDescriptor: String, isInterface: Boolean) {
                if (insnOwner == owner && insnName == name) bridges.putIfAbsent(name + descriptor, insnName + insnDescriptor)
            }
        }
    }, ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
    return bridges
}
