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

// The interfaces using their type parameter as definitely not nullable, or as nullable, in a type argument of their supertype,
// which the Java interfaces of the test module extend, see JavaPlatformBoxes, and TestPlatformSupertypeExtensions.kt,
// compiled apart from these Java sources, as kotlinc fails on a Java source referring to a Kotlin class
// of the same compilation whose supertype takes a T & Any

interface PlatformBox<T>

interface PlatformWrap<T>

interface PlatformNotNullBox<T> : PlatformBox<T & Any>

interface PlatformNullableBox<T> : PlatformBox<T?>

// a contravariant one, which a Java interface gives a platform type, like PlatformSink<String!>

interface PlatformSink<in T>

// of a covariant, and a contravariant, type parameter, which a Java interface gives the boxes of platform types

interface PlatformMixed<out A, in B>

// an invariant pair of a nullable, and a definitely not nullable, type argument, which a Java interface gives the platform type,
// like PlatformPair<V!?, V & Any>, see JavaPlatformNullableAndNotNullPair

interface PlatformPair<A, B>

interface PlatformNullableAndNotNullPair<T> : PlatformPair<T?, T & Any>

// taking its type parameter as definitely not nullable within a collection, an array, and a nested collection,
// which a Java class and a Java interface give a platform type (#431)

interface DefinitelyNotNullPut<T> {
    fun put(t: List<T & Any>)
    fun putAll(t: Array<T & Any>)
    fun putNested(t: List<List<T & Any>>)
}

// taking its type parameter, and collections of it, which a Java class gives a collection of arrays of an open class,
// whose mutable values kotlinc does not check as of a Java method (#441)

interface ElementCollectionPut<T> {
    fun one(t: T)
    fun put(t: List<T>)
    fun putNested(t: List<List<T>>)
}

// a triple using its type parameter as definitely not nullable next to the type parameter itself,
// which a Java interface of the test module gives as the platform type, like PlatformTriple<V!, V & Any, List<V!>>, see #423

interface PlatformTriple<A, B, C>

interface PlatformNotNullMidTriple<A> : PlatformTriple<A, A & Any, List<A>>
