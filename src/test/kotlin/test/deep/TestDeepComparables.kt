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

package com.xemantic.kotlin.introspection.test.deep

// a class comparable to what is comparable to it, see #343, as the receiver of an extension on a type parameter comparable
// to itself, see #376: kotlinc incorporates the type it is comparable to, Comparable<DeepComparable>, into the bound,
// asking whether DeepComparable is a Comparable<DeepComparable>, endlessly, until it gives up with "Arguments depth is too high",
// so that x.deepSelf() does not compile, nor x.deepBounded(), nor x.coerceAtLeast(x), also of a subclass,
// while x.deepAny() does
interface DeepComparable : Comparable<Comparable<DeepComparable>>

interface DeepComparableSub : DeepComparable

fun <T : Comparable<T>> T.deepSelf() {}

fun <A : Comparable<A>, B : A> B.deepBounded() {}

fun <T> T.deepAny() {}

// an intersection the type parameter is inferred as, see #376: kotlinc infers T as String & DeepComparable,
// and asks whether it is comparable to itself by each of its types, endlessly by DeepComparable
interface DeepSink<in A, in B>

fun <T : Comparable<T>> DeepSink<T, T>.deepSinkOfComparable() {}

interface DeepStringSink : DeepSink<String, DeepComparable>

// an intersection of upper types only, see #376: kotlinc infers T as DeepComparable & Comparable<DeepComparable>,
// telling first whether one of them is a subtype of the other, endlessly, so that neither x.deepSinkOfAny() compiles,
// nor x.deepSinkOfChars(), while both do on a DeepStringSink, though String & DeepComparable is an empty intersection
fun <T> DeepSink<T, T>.deepSinkOfAny() {}

fun <T : CharSequence> DeepSink<T, T>.deepSinkOfChars() {}

interface DeepComparableSink : DeepSink<DeepComparable, Comparable<DeepComparable>>

// two types the type parameter is inferred from, see #376: kotlinc tells their common supertype, asking whether
// DeepComparable is a Comparable<DeepComparable>, endlessly
interface DeepSource<out A, out B>

fun <T> DeepSource<T, T>.deepSourceOfAny() {}

interface DeepComparableSource : DeepSource<DeepComparable, Comparable<DeepComparable>>

// a witness of a type parameter of the class bounded by itself, see #334, like DeepComparable of the extension for V : Comparable<V>,
// is none, as kotlinc fails to tell whether it satisfies the bound, see #376, while String is, x.deepSame() compiling for a DeepMap<String>
interface DeepMap<V : Comparable<V>> : Map<V, V>

fun <T : Comparable<T>> Map<T, DeepComparable>.deepValues() {}

fun <T : Comparable<T>> Map<T, T>.deepSame() {}

// a type parameter of the class matched in an invariant position against a type of the receiver, see #399,
// like V of DeepSamePair<V> against the DeepComparable of DeepPair<T, DeepComparable>, can be only that type,
// so that the extension is callable only when it is on that witness: x.deepSecond() fails on a DeepSamePair<DeepComparable>
// with "Arguments depth is too high", and on a DeepSamePair of any other type with a receiver type mismatch,
// also through a MutableList<V>, while x.stringSecond() compiles on a DeepSamePair<String>
interface DeepPair<A, B>

interface DeepSamePair<V> : DeepPair<V, V>

interface DeepListPair<V> : DeepPair<MutableList<V>, V>

fun <T : Comparable<T>> DeepPair<T, DeepComparable>.deepSecond() {}

fun <T : Comparable<T>> DeepPair<T, String>.stringSecond() {}

fun <T : Comparable<T>> DeepPair<MutableList<DeepComparable>, T>.deepListFirst() {}

// also of a type parameter of the class matched as definitely not nullable, or as a platform type, see #423,
// like V of DeepNotNullPair<V> against the DeepComparable of DeepPair<T, DeepComparable>, which can be only that type,
// or its nullable one, x.deepSecond() failing on a DeepNotNullPair<DeepComparable> with "Arguments depth is too high",
// and on a DeepNotNullPair<DeepComparable?> as DeepComparable? is no Comparable<DeepComparable?>,
// while x.nullableStringSecond() compiles on a DeepNotNullPair<String?>, and on a DeepJavaSamePair<String>, whose String!
// matches T? too, and of a class whose other type parameter the supertype does not refer to, like W of DeepUnusedPair<V, W>
fun <T : Comparable<T>> DeepPair<T?, String>.nullableStringSecond() {}

interface DeepNotNullPair<V> : DeepPair<V, V & Any>

interface DeepJavaSamePair<V> : JavaDeepSamePair<V>

interface DeepUnusedPair<V, W> : DeepPair<V, V>

// but not of a type parameter of the class matched against a type parameter of the extension, see #399:
// x.deepMiddle() compiles on a DeepMiddleTriple<String, DeepComparable, Int>, its Y the only one taken as DeepComparable
interface DeepTriple<A, B, C>

interface DeepMiddleTriple<X, Y, Z> : DeepTriple<X, Y, Z>

fun <T : Comparable<T>, U : Comparable<U>> DeepTriple<T, DeepComparable, U>.deepMiddle() {}

// a witness kotlinc fails on tells nothing of the other ones, see #399: x.markedFirst() fails on
// a DeepMarkedTriple<MarkedDeepComparable>, but compiles on a DeepMarkedTriple<MarkedComparable>, a witness given after it
interface DeepMarker

interface MarkedDeepComparable : DeepMarker, Comparable<Comparable<MarkedDeepComparable>>

interface MarkedComparable : DeepMarker, Comparable<MarkedComparable>

interface DeepMarkedTriple<V> : DeepTriple<V, MarkedDeepComparable, MarkedComparable>

fun <U> DeepTriple<U, MarkedDeepComparable, MarkedComparable>.markedFirst() where U : DeepMarker, U : Comparable<U> {}
