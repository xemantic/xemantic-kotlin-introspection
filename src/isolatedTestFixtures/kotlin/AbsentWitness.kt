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

package com.xemantic.kotlin.introspection.isolated

// a type parameter bounded by Absent withholds the witnesses of the type parameters of the class, see #362,
// like String of V, and Absent of W, which make a Map<V, V> a Map<T, T> of T : Comparable<T> when Absent is there,
// while the class itself, whose supertypes do not refer to Absent, can be reflected without it
interface AbsentBoundedKeyMap<V, W : Absent> : Map<V, V>

fun <T : Comparable<T>> Map<T, T>.absentSameComparables() {}

// Absent only nested in a type argument of a bound, which the JDK reifies only when asked for, see #386,
// withholds the witnesses as well, like String of V, and List<Absent> of W
interface AbsentNestedBoundKeyMap<V, W : List<Absent>> : Map<V, V>

// Absent only in a bound of the extension, the class itself not referring to it, see #386:
// when Absent is missing, kotlinc rejects the call, as it cannot access the class
interface AbsentFreeKeyMap<V> : Map<V, V>

fun <T : Comparable<T>, A : Absent> Map<T, T>.absentBoundedSameComparables(absent: A) {}

// a supertype of the class itself naming Absent, not one the receiver is matched against, see #386:
// the class is listed without Absent, its witnesses withheld, as its generic signature cannot be reified
interface AbsentComparableKeyMap<V> : Map<V, V>, Comparable<Absent>

abstract class AbsentListKeyMap<V> : ArrayList<Absent>(), Map<V, V>

// Absent past the witnesses the bounds of the other type parameters refer to, see #419,
// like String of T making a Map<V, U> a Map<List<T>, Set<T>> by V of List<String> and U of Set<String>,
// withholds the witnesses as well, as W5 of Absent would be one only when Absent is there
interface AbsentFirstClosed

interface AbsentSecondClosed

interface AbsentThirdClosed

interface AbsentFourthClosed

interface AbsentManyBoundedMap<V, U, W1 : AbsentFirstClosed, W2 : AbsentSecondClosed, W3 : AbsentThirdClosed, W4 : AbsentFourthClosed, W5 : Absent> : Map<V, U>

fun <T : Comparable<T>> Map<List<T>, Set<T>>.absentListKeysOfSetValues() {}

// Absent pushed past the 16th witness by the many types the bounds of the other type parameters refer to, see #419,
// withholds the witnesses as well, also nested in a type argument, or made nullable
interface AbsentFifthClosed

interface AbsentSixthClosed

interface AbsentSeventhClosed

interface AbsentEighthClosed

interface AbsentPairBoundedMap<
    V,
    U,
    W1 : Pair<Pair<AbsentFirstClosed, AbsentSecondClosed>, Pair<AbsentThirdClosed, AbsentFourthClosed>>,
    W2 : Pair<Pair<AbsentFifthClosed, AbsentSixthClosed>, Pair<AbsentSeventhClosed, AbsentEighthClosed>>,
    W3 : Absent
> : Map<V, U>

interface AbsentNestedPairBoundedMap<
    V,
    U,
    W1 : Pair<Pair<AbsentFirstClosed, AbsentSecondClosed>, Pair<AbsentThirdClosed, AbsentFourthClosed>>,
    W2 : Pair<Pair<AbsentFifthClosed, AbsentSixthClosed>, Pair<AbsentSeventhClosed, AbsentEighthClosed>>,
    W3 : Pair<AbsentFirstClosed, Absent?>
> : Map<V, U>

// a W bounded by a class on the classpath whose supertype is missing, like AbsentSubtype of Absent,
// which no supertype of the class refers to, is given its bound, which kotlinc takes when Absent is missing, see #456
open class AbsentSubtype : Absent()

interface AbsentSubtypeBoundedMap<V, U, W1 : AbsentFirstClosed, W2 : AbsentSubtype> : Map<V, U>

// a W bounded by a type taking a class missing from the classpath as a contravariant type argument, like Comparable<Absent>,
// which no supertype of the class refers to, is given Comparable<Any?>, which kotlinc takes when Absent is missing, see #456
interface AbsentComparableBoundedKeyMap<V, W : Comparable<Absent>> : Map<V, V>
