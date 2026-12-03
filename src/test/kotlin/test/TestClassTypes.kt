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

package com.xemantic.kotlin.introspection.test

import kotlin.reflect.KClass

// Data class
data class DataTestClass(
    val id: Int,
    val name: String
)

// Value class (inline class)
@JvmInline
value class ValueTestClass(val value: String)

// Object (singleton)
object ObjectTestClass {
    val name: String = "singleton"
    fun greet(): String = "Hello from $name"
}

// Simple enum class
enum class EnumTestClass {
    FIRST,
    SECOND,
    THIRD
}

// Rich enum class with constructor, properties and functions
enum class RichEnumTestClass(val code: Int, val label: String) {
    ALPHA(1, "Alpha"),
    BETA(2, "Beta"),
    GAMMA(3, "Gamma");

    val displayName: String get() = "$label ($code)"

    fun isFirst(): Boolean = this == ALPHA
}

// Enum class whose only member after the entries is a companion object
enum class CompanionOnlyEnum {
    RED,
    GREEN;

    companion object {
        fun default(): CompanionOnlyEnum = RED
    }
}

// Enum class without entries, whose only member is a companion object
enum class EntrylessCompanionEnum {
    ;

    companion object {
        fun x(): Int = 1
    }
}

// Enum class without entries, but with members
enum class EntrylessEnum {
    ;

    val a: Int get() = 1

    fun f1() {}

    fun f2() {}
}

// Enum class without entries, whose only member is a nested class
enum class EntrylessNestedEnum {
    ;

    class Nested
}

// Enum class without entries, with a member and extensions
enum class EntrylessExtendedEnum {
    ;

    fun f() {}
}

fun EntrylessExtendedEnum.e1() {}

fun EntrylessExtendedEnum.e2() {}

// Enum class with entries named in backticks, which unescaped would be rendered on lines shaped like
// the continuation of a member: indented deeper, or a closing brace
enum class BacktickedEntryEnum {
    FIRST,
    ` SECOND`,
    `}`;

    fun f() {}
}

// Enum class whose companion object declares functions named like the generated valueOf,
// one of the same signature, which EnumWithCompanionValueOf.valueOf("A") does not call, calling the generated one,
// and an overload, which EnumWithCompanionValueOf.valueOf(0) calls
enum class EnumWithCompanionValueOf {
    A;

    companion object {
        fun valueOf(value: String): Int = value.length
        fun valueOf(ordinal: Int): EnumWithCompanionValueOf = entries[ordinal]
    }
}

// a companion object inheriting members of the signatures of the generated ones, see #417,
// called only as EnumWithInheritingCompanion.Companion.valueOf("A"), .values(), or .entries,
// as EnumWithInheritingCompanion.valueOf("A") calls the generated one
interface EnumCompanionBase {
    fun valueOf(value: String): Int = value.length
    fun values(): Int = 0
    val entries: Int get() = 0
}

enum class EnumWithInheritingCompanion {
    A;

    companion object : EnumCompanionBase
}

// a companion object member of the signature of the generated valueOf, taking a context parameter, see #443,
// called only as EnumWithContextCompanionValueOf.Companion.valueOf("A"),
// as also with("") { EnumWithContextCompanionValueOf.valueOf("A") } calls the generated one
enum class EnumWithContextCompanionValueOf {
    A;

    companion object {
        context(prefix: String)
        fun valueOf(value: String): Int = (prefix + value).length
    }
}

// extensions on the supertype of a companion object named like the generated members, see #443,
// called only as EnumWithExtendedCompanion.Companion.valueOf("A"), .values(), or .entries,
// as EnumWithExtendedCompanion.valueOf("A") calls the generated one
interface EnumCompanionSupertype

enum class EnumWithExtendedCompanion {
    A;

    companion object : EnumCompanionSupertype
}

fun EnumCompanionSupertype.valueOf(value: String): Int = value.length

fun EnumCompanionSupertype.values(): Int = 0

val EnumCompanionSupertype.entries: Int get() = 0

// Annotation class
annotation class AnnotationTestClass(
    val message: String = ""
)

// Annotation class with default values of various types
annotation class AnnotationDefaultsTestClass(
    val times: Int = 3,
    val label: String = "say \"hi\"",
    val enabled: Boolean = true,
    val ratio: Double = 0.5,
    val big: Long = 10L,
    val letter: Char = 'k',
    val level: DeprecationLevel = DeprecationLevel.ERROR,
    val type: KClass<*> = String::class,
    val tags: Array<String> = ["a", "b"],
    val required: String
)

// Annotation class with default values referring to nested classes, one named with a $
annotation class NestedClassReferenceAnnotation(
    val nested: KClass<*> = NestedClassesHolder.NestedClass::class,
    val dollar: KClass<*> = NestedClassesHolder.`Dollar$Nested`::class
)

// Class with companion object
class CompanionTestClass {
    companion object {
        const val CONSTANT: String = "const"
        private const val PRIVATE_CONSTANT: String = "private"
        fun create(): CompanionTestClass = CompanionTestClass()
    }
}

// Nested class with companion object
class NestedCompanionTestClass {
    class Inner {
        companion object {
            fun create(): Inner = Inner()
        }
    }
}

// Class with enough members for the companion object to straddle a page boundary
class PaginatedCompanionClass {
    val a1: Int = 1
    val a2: Int = 2
    val a3: Int = 3
    val a4: Int = 4
    val a5: Int = 5
    fun f6() {}
    fun f7() {}
    fun f8() {}
    fun f9() {}
    companion object {
        const val CONSTANT: String = "const"
        fun create(): PaginatedCompanionClass = PaginatedCompanionClass()
    }
}

// Class with nested classes of all kinds, including the hidden and synthetic ones,
// not named *TestClass, so that it does not shift the search results of the other tests
class NestedClassesHolder {
    class NestedClass
    inner class NestedInnerClass
    interface NestedInterface
    object NestedObject
    enum class NestedEnum { A, B }
    data class NestedData(val value: String) : NestedInterface
    protected class NestedProtectedClass
    private class NestedPrivateClass
    internal class NestedInternalClass
    // legitimately named with a $, like the synthetic nested classes are
    class `Dollar$Nested`
    class `$Prefixed`
    // shaped like the $serializer generated by kotlinx.serialization, which is a HIDDEN deprecated object,
    // listed in the metadata of its outer class, while its class file is not ACC_SYNTHETIC
    @Deprecated("This synthesized declaration should not be used directly", level = DeprecationLevel.HIDDEN)
    object `$serializer` : Comparator<NestedClassesHolder> {
        override fun compare(a: NestedClassesHolder, b: NestedClassesHolder): Int = 0
    }
    companion object {
        fun create(): NestedClassesHolder = NestedClassesHolder()
    }
    // compiled into an anonymous NestedClassesHolder$anonymous$1 class
    fun anonymous(): Any = object {}
    // compiled with the synthetic NestedClassesHolder$WhenMappings class
    fun whenMapping(nestedEnum: NestedEnum): Int = when (nestedEnum) {
        NestedEnum.A -> 1
        NestedEnum.B -> 2
    }
}

// The private property of an enum constructor parameter is not part of the API, unlike the parameter
enum class PrivatePropertyEnum(private val code: Int, val label: String) {
    A(1, "a");
    fun codeOf(): Int = code
}

// The companion object of an annotation class with parameters is not rendered, so it is not loaded either
annotation class CompanionAnnotation(val value: Int) {
    companion object {
        const val DEFAULT: Int = 1
    }
}
