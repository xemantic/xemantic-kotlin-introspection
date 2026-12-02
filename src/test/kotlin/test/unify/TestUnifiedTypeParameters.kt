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

package com.xemantic.kotlin.introspection.test.unify

import com.xemantic.kotlin.introspection.test.PlatformPair
import com.xemantic.kotlin.introspection.test.other.JavaPlatformNullableAndNotNullPair
import com.xemantic.kotlin.introspection.test.other.JavaUnifiedListPair
import com.xemantic.kotlin.introspection.test.other.JavaUnifiedNotNullFirstPair
import com.xemantic.kotlin.introspection.test.other.JavaUnifiedNotNullSecondConsumer
import com.xemantic.kotlin.introspection.test.other.JavaUnifiedNotNullStringPair
import com.xemantic.kotlin.introspection.test.other.JavaUnifiedNullableFirstPair
import com.xemantic.kotlin.introspection.test.other.JavaUnifiedNullableListWrap
import com.xemantic.kotlin.introspection.test.other.JavaUnifiedThroughNullableNotNullPair

// A type parameter of a class matched against the types of an extension referring to its type parameters,
// in invariant positions, takes one type in all of them, like V of UnifiedSame<V> : UnifiedPair<V, V>,
// which is both T, and UnifiedWrap<T>, of UnifiedPair<T, UnifiedWrap<T>>, so that no T makes it callable

interface UnifiedPair<A, B>

interface UnifiedWrap<T>

interface UnifiedSame<V> : UnifiedPair<V, V>

interface UnifiedWrappedPair<V> : UnifiedPair<V, UnifiedWrap<V>>

fun <T> UnifiedPair<T, T>.unifiedSame() {}

fun <T> UnifiedPair<T, UnifiedWrap<T>>.unifiedWrapped() {}

fun <T> UnifiedPair<UnifiedWrap<T>, T>.unifiedWrapping() {}

fun <T> UnifiedPair<T, List<T>>.unifiedListed() {}

fun <T> UnifiedPair<UnifiedWrap<T>, List<T>>.unifiedWrappedListed() {}

// V of String? is T? of T of String?

fun <T> UnifiedPair<T?, T>.unifiedNullable() {}

// but no T : Any is T?

fun <T : Any> UnifiedPair<T?, T>.unifiedNotNullable() {}

// a type parameter taking a type of a class satisfies its bounds by that class,
// like T of UnifiedWrap<String>, which is no Comparable, while T of String is a CharSequence

fun <T : Comparable<T>> UnifiedPair<T, UnifiedWrap<String>>.unifiedComparableWrapped() {}

fun <T : CharSequence> UnifiedPair<T, String>.unifiedCharSequences() {}

// and the subtypes of a type parameter, like String of a covariant position, or W<V> of U : T,
// are subtypes of its bounds, like Enum<V> of a V which T is

interface UnifiedEnumKeys<V : Enum<V>> : Map<V, String>

fun <T> Map<T, T>.unifiedSameKeysAndValues() {}

fun <T, U : T> Map<T, U>.unifiedBoundedValues() {}

interface UnifiedEnumWrappedPair<V : Enum<V>> : UnifiedPair<V, UnifiedWrap<V>>

fun <T, U : T> UnifiedPair<T, U>.unifiedBoundedPair() {}

// a nullable subtype, like V? of U : T, makes the type parameter bounding it nullable, like V, which no T : Comparable<T> is

interface UnifiedNullablePair<V> : UnifiedPair<V?, V>

fun <T : Comparable<T>, U : T> UnifiedPair<U, T>.unifiedBoundedComparable() {}

fun <T, U : T> UnifiedPair<U, T>.unifiedBounded() {}

// a mutable collection is no read-only one, like V of UnifiedSame<V> both MutableList<T>, and List<T>, see #366,
// unlike a platform type of Java, (Mutable)List<V!>!, which is either

fun <T> UnifiedPair<MutableList<T>, List<T>>.unifiedMutableAndReadOnlyLists() {}

interface UnifiedJavaListPair<V> : JavaUnifiedListPair<V>

fun <T> UnifiedPair<MutableList<T>, MutableList<T>>.unifiedMutableLists() {}

// a type argument of Java annotated as nullable, or not, is no platform type, like UnifiedPair<V?, V!> of UnifiedPair<@Nullable V, V>,
// no UnifiedPair<String, String>, or UnifiedPair<V & Any, V!> of UnifiedPair<@NotNull V, V>, no UnifiedPair<String?, String>, see #382

interface UnifiedJavaNullableFirstPair<V> : JavaUnifiedNullableFirstPair<V>

interface UnifiedJavaNotNullFirstPair<V> : JavaUnifiedNotNullFirstPair<V>

// also a type of a class, like the UnifiedPair<String, V!> of UnifiedPair<@NotNull String, V>

interface UnifiedJavaNotNullStringPair<V> : JavaUnifiedNotNullStringPair<V>

fun UnifiedPair<String, String>.unifiedStringPair() {}

fun UnifiedPair<String?, String>.unifiedNullableStringFirst() {}

// Nothing does not count as a type argument making an extension callable, see #366,
// like V of UnifiedSameKeyMap<V> : Map<V, V>, a T : Enum<T>, and a subtype of the final String, which only Nothing is both of,
// while V of String is a T : Comparable<T>

interface UnifiedSameKeyMap<V> : Map<V, V>

fun <T : Enum<T>> Map<T, String>.unifiedEnumKeysOfStrings() {}

fun <T : Comparable<T>> Map<T, String>.unifiedComparableKeysOfStrings() {}

// nor V, a T? as a key, a subtype of the value T, which is nullable then, no T : Any, see #382

fun <T : Any> Map<T?, T>.unifiedNullableKeysOfNotNullValues() {}

fun <T> Map<T?, T>.unifiedNullableKeys() {}

// nor V of UnifiedSame<V> standing for the Nothing of UnifiedPair<Nothing, T>

fun <T> UnifiedPair<Nothing, T>.unifiedNothingFirst() {}

// nor V : CharSequence of a covariant position, a subtype of the final Int, or of Nothing, which only Nothing is,
// while V of String is a UnifiedProducer<String>

interface UnifiedProducer<out T>

interface UnifiedCharSequenceProducer<V : CharSequence> : UnifiedProducer<V>

fun UnifiedProducer<Int>.unifiedInts() {}

fun UnifiedProducer<String>.unifiedStrings() {}

fun UnifiedProducer<Nothing>.unifiedNothings() {}

// also when bounded through another type parameter of the class, like V : U of U : CharSequence, see #382

interface UnifiedBoundedThroughProducer<V : U, U : CharSequence> : UnifiedProducer<V>

// nor is a JDK class named in Kotlin another class, like the java.util.ArrayList<T> of ArrayList<T> no MutableList<T>,
// or java.util.List<T> neither MutableList<T>, nor List<T>, see #382, while V of java.util.List<String> is both java.util.List<T>

fun <T> UnifiedPair<ArrayList<T>, MutableList<T>>.unifiedArrayListAndMutableList() {}

fun <T> UnifiedPair<java.util.List<T>, MutableList<T>>.unifiedJdkAndMutableLists() {}

fun <T> UnifiedPair<java.util.List<T>, List<T>>.unifiedJdkAndReadOnlyLists() {}

fun <T> UnifiedPair<java.util.List<T>, java.util.List<T>>.unifiedJdkLists() {}

// an invariant type parameter of the extension inferred from an out Nothing projection, like T of MutableList<T>
// for MutableList<out Nothing>, as kotlinc infers it, unlike T? of MutableList<T?>, see #382

interface UnifiedOutNothingWrap : UnifiedWrap<MutableList<out Nothing>>

fun <T> UnifiedWrap<MutableList<T>>.unifiedWrappedMutableList() {}

fun <T : Comparable<T>> UnifiedWrap<out MutableList<T>>.unifiedWrappedComparableMutableList() {}

fun <T> UnifiedWrap<MutableList<T?>>.unifiedWrappedNullableMutableList() {}

// a nullable type of a contravariant position is no subtype of a type parameter of the class which is never nullable,
// like T? of V & Any, of the @NotNull V of Java, or of V of V : Any, see #403

interface UnifiedConsumerPair<in A, in B>

interface UnifiedNotNullSecondConsumer<V> : UnifiedConsumerPair<V, V & Any>

interface UnifiedNotNullableConsumer<V : Any> : UnifiedConsumerPair<V, V>

interface UnifiedJavaNotNullSecondConsumer<V> : JavaUnifiedNotNullSecondConsumer<V>

fun <T : Any> UnifiedConsumerPair<T, T?>.unifiedNullableSecondConsumed() {}

fun <T> UnifiedConsumerPair<T?, T>.unifiedNullableFirstConsumed() {}

fun <T> UnifiedConsumerPair<T, T>.unifiedConsumed() {}

// nor is a nullable type of a covariant position a subtype of a type parameter bounded by a definitely not nullable one,
// like V? of U : T & Any, see #403

interface UnifiedProducerPair<out A, out B>

interface UnifiedNullableProducer<V> : UnifiedProducerPair<V?, V?>

fun <T, U : T & Any> UnifiedProducerPair<T, U>.unifiedNotNullBoundedProduced() {}

fun <T, U : T> UnifiedProducerPair<T, U>.unifiedBoundedProduced() {}

// a platform type made nullable, like V!? of T? of PlatformPair<T?, T & Any> for T of V!, is nullable, V?,
// like the @Nullable T of Java for T of V!, see #403

interface UnifiedJavaPlatformNullableAndNotNullPair<V> : JavaPlatformNullableAndNotNullPair<V>

fun <T> PlatformPair<T, T>.unifiedPlatformSame() {}

fun <T> PlatformPair<T?, T>.unifiedPlatformNullableFirst() {}

interface UnifiedJavaThroughNullableNotNullPair<V> : JavaUnifiedThroughNullableNotNullPair<V>

// an invariant type parameter of the extension of the type argument of the class of Nothing taken as out Nothing, and the other way round,
// like T & Any of MutableList<T & Any> for MutableList<out Nothing>, or T of MutableList<out T> for MutableList<Nothing>,
// and of Any? as in Any?, like T of MutableList<T> for MutableList<in Any?>, and in Nothing as the star projection, out Any?, see #403

fun <T> UnifiedWrap<MutableList<T & Any>>.unifiedWrappedNotNullMutableList() {}

fun <T> UnifiedWrap<MutableList<out T>>.unifiedWrappedOutMutableList() {}

fun <T : Any> UnifiedWrap<MutableList<out T>>.unifiedWrappedOutNotNullMutableList() {}

interface UnifiedNothingWrap : UnifiedWrap<MutableList<Nothing>>

interface UnifiedInAnyWrap : UnifiedWrap<MutableList<in Any?>>

interface UnifiedInNothingWrap : UnifiedWrap<MutableList<in Nothing>>

// but not where the type parameter pinned to Nothing in an invariant position is a supertype of a type parameter of the class,
// like V of UnifiedPinningPair<MutableList<Nothing>, V> for UnifiedPinningPair<MutableList<out T>, T>, then only Nothing, see #403

interface UnifiedPinningPair<A, out B>

interface UnifiedNothingPinningPair<V> : UnifiedPinningPair<MutableList<Nothing>, V>

interface UnifiedOutNothingPinningPair<V> : UnifiedPinningPair<MutableList<out Nothing>, V>

fun <T> UnifiedPinningPair<MutableList<out T>, T>.unifiedPinnedOut() {}

fun <T> UnifiedPinningPair<MutableList<T & Any>, T>.unifiedPinnedNotNull() {}

// the @Nullable T of Java given a Java collection, like (Mutable)List<String!>? of java.util.List<String>, stays either of them, see #403

interface UnifiedJavaNullableListWrap : JavaUnifiedNullableListWrap

fun <T : MutableList<String>> UnifiedWrap<T?>.unifiedWrappedNullableMutableStrings() {}

fun <T : MutableList<String>?> UnifiedWrap<T>.unifiedWrappedMutableStringsOrNull() {}

// the other ones of the nullable types of a contravariant position against V & Any, see #403

fun <T> UnifiedConsumerPair<T, T?>.unifiedNullableSecondOfAnyConsumed() {}

fun <T : Any> UnifiedConsumerPair<T?, T?>.unifiedNullablesConsumed() {}

// a JDK class named in Kotlin tells its class, like java.util.AbstractList, which no V : Number is, see #403

interface UnifiedNumberPair<V : Number> : UnifiedPair<V, V>

fun <T, U> UnifiedPair<T, U>.unifiedSerializableLists() where T : java.io.Serializable, T : java.util.AbstractList<String> {}

fun <T, U> UnifiedPair<T, U>.unifiedSerializableNumbers() where T : java.io.Serializable, T : Number {}

// nor where it pins a type parameter of the class to Nothing, like V of MutableList<V>, the T of UnifiedPair<T & Any, T>,
// which is the MutableList<out Nothing> as well, see #403

interface UnifiedOutNothingThroughPair<V> : UnifiedPair<MutableList<out Nothing>, MutableList<V>>

fun <T> UnifiedPair<T & Any, T>.unifiedNotNullFirstPair() {}
