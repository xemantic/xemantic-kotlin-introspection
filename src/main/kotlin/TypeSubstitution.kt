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

import kotlin.metadata.KmAnnotation
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmFunction
import kotlin.metadata.KmProperty
import kotlin.metadata.KmPropertyAccessorAttributes
import kotlin.metadata.KmType
import kotlin.metadata.KmTypeParameter
import kotlin.metadata.KmTypeProjection
import kotlin.metadata.KmValueParameter
import kotlin.metadata.Modality
import kotlin.metadata.declaresDefaultValue
import kotlin.metadata.hasConstant
import kotlin.metadata.hasNonStableParameterNames
import kotlin.metadata.isConst
import kotlin.metadata.isCrossinline
import kotlin.metadata.isDefinitelyNonNull
import kotlin.metadata.isDelegated
import kotlin.metadata.isExpect
import kotlin.metadata.isExternal
import kotlin.metadata.isInfix
import kotlin.metadata.isInline
import kotlin.metadata.isLateinit
import kotlin.metadata.isNoinline
import kotlin.metadata.isNotDefault
import kotlin.metadata.isNullable
import kotlin.metadata.isOperator
import kotlin.metadata.isReified
import kotlin.metadata.isSuspend
import kotlin.metadata.isTailrec
import kotlin.metadata.isVar
import kotlin.metadata.jvm.annotations
import kotlin.metadata.jvm.getterSignature
import kotlin.metadata.jvm.setterSignature
import kotlin.metadata.jvm.signature
import kotlin.metadata.kind
import kotlin.metadata.modality
import kotlin.metadata.visibility

/*
 * The declarations of the members of a supertype with the type arguments given by an inheriting class substituted
 * for the type parameters of the supertype, like `fun take(): String` of `fun take(): T` of `Container<T>`,
 * inherited as `Container<String>`, so that they read as members of the inheriting class.
 * They are copies, as the declarations of the metadata are shared, and they are only rendered,
 * while the declarations themselves tell their overrides, and their deprecations.
 */

/**
 * This type with the type arguments of the [substitution], by the ids of the type parameters they are given for,
 * substituted for these type parameters, or this very type, when it refers to none of them.
 * A type argument is nullable also when the type parameter is used as nullable, like `T?`,
 * and not nullable when the type parameter is used as definitely not nullable, like `T & Any`,
 * which a type argument which is a type parameter itself stays, like `U & Any`, unless it is used as nullable, like `U?`,
 * whether it is rendered so decided by the bounds of the type parameters in scope, see [notNullableTypeParameters],
 * as the substitution does not tell them, like the `U : Any` of a class inheriting the member, whose `U & Any` does not compile.
 */
internal fun KmType.substituted(substitution: Map<Int, KmType>): KmType {
    if (substitution.isEmpty()) return this
    val classifier = classifier
    if (classifier is KmClassifier.TypeParameter) {
        val argument = substitution[classifier.id] ?: return this
        return argument.copy().also { type ->
            type.isNullable = !isDefinitelyNonNull && (isNullable || argument.isNullable)
            // only a type parameter can be definitely not nullable, and not when used as nullable, (U & Any)? being U?
            type.isDefinitelyNonNull = argument.classifier is KmClassifier.TypeParameter && !type.isNullable &&
                (isDefinitelyNonNull || argument.isDefinitelyNonNull)
            // a platform type of Java is not nullable when used as definitely not nullable, like String of String! & Any,
            // or V & Any of V! & Any, no longer flexible, but for what its markers tell, like the mutability of (Mutable)List<V!>,
            // whose type arguments stay platform types
            if (isDefinitelyNonNull) type.flexibleTypeUpperBound = null
            // and of either nullability no longer, like the Integer a Java class gives for the T of List<T & Any>, see JAVA_PLATFORM_MARKER
            if (isDefinitelyNonNull) type.annotations.removeAll { it.className == JAVA_PLATFORM_MARKER }
            // a platform type nested in a value parameter of Java stays one, like the String! of T[] given String, see JAVA_PLATFORM_MARKER
            if (isJavaPlatform && !isDefinitelyNonNull && !type.isJavaPlatform) type.annotations += KmAnnotation(JAVA_PLATFORM_MARKER, emptyMap())
        }
    }
    val arguments = arguments.map { projection ->
        val type = projection.type ?: return@map projection
        val substituted = type.substituted(substitution)
        if (substituted === type) projection else KmTypeProjection(projection.variance, substituted)
    }
    val outerType = outerType?.let { it.substituted(substitution) }
    if (outerType === this.outerType && arguments.indices.all { arguments[it] === this.arguments[it] }) return this
    // the abbreviation of a typealias, and the upper bound of a flexible type, neither of them rendered,
    // would tell the type arguments not substituted
    return copy(arguments, outerType).also {
        it.abbreviatedType = null
        it.flexibleTypeUpperBound = null
    }
}

/**
 * The ids of the [typeParameters], declared in one scope, like the ones of a class and of its outer classes,
 * or the ones of a member, whose bounds are not nullable, like `U : Any`, `B : A` of `A : Any`, or `R : String`,
 * so that their uses as definitely not nullable are rendered as just these type parameters, like `U`,
 * as `U & Any` does not compile, it requires a type parameter of nullable bounds,
 * also the ids of the [notNullable] type parameters of an enclosing scope, like of the class of a member,
 * which the [typeParameters] might be bounded by.
 * A type parameter of the enclosing scope which is not known to be not nullable is told nullable,
 * like the one of its implicit `Any?` bound.
 */
internal fun notNullableTypeParameters(typeParameters: List<KmTypeParameter>, notNullable: Set<Int> = emptySet()): Set<Int> {
    if (typeParameters.isEmpty()) return notNullable
    val result = HashSet(notNullable)
    fun KmType.isNotNullable(): Boolean = !isNullable && when (val classifier = classifier) {
        is KmClassifier.TypeParameter -> isDefinitelyNonNull || classifier.id in result
        else -> true
    }
    // until no more is found, as a bound might be declared after the type parameter it bounds, a cycle never being one
    while (true) {
        val found = typeParameters.filter { it.id !in result && it.upperBounds.any { bound -> bound.isNotNullable() } }
        if (found.isEmpty()) return result
        found.mapTo(result) { it.id }
    }
}

/**
 * The type parameters in scope of a rendered declaration, like the ones of a class, of its outer classes, and of a member:
 * their [names] by their ids, and the ids of the [notNullable] ones, see [notNullableTypeParameters],
 * whose uses as definitely not nullable are rendered as just these type parameters, like `U` of `U : Any`,
 * while the ones of the other type parameters are rendered so, like `T & Any`.
 * Kept together, so that no rendering is given the names without telling the not nullable ones,
 * rendering an invalid `U & Any`.
 *
 * @param isIgnoringDefinitelyNotNull whether no use as definitely not nullable is rendered so,
 *   see [ignoringDefinitelyNotNull].
 */
internal class TypeParameterScope(
    val names: Map<Int, String>,
    val notNullable: Set<Int>,
    private val isIgnoringDefinitelyNotNull: Boolean = false
) {

    /**
     * Whether a use as definitely not nullable of the type parameter of the [id] is rendered so, like `T & Any`,
     * rather than as just the type parameter, like `T`, also of one outside of this scope, unless ignoring them.
     */
    fun isRenderedDefinitelyNotNull(id: Int): Boolean = !isIgnoringDefinitelyNotNull && id !in notNullable

    /**
     * This scope with the [typeParameters] declared within it, like the ones of a member of a class,
     * which might be bounded by the ones of this scope, like `R : T`.
     */
    fun withDeclared(typeParameters: List<KmTypeParameter>): TypeParameterScope =
        if (typeParameters.isEmpty()) this else TypeParameterScope(
            names + typeParameters.associate { it.id to it.name },
            notNullableTypeParameters(typeParameters, notNullable),
            isIgnoringDefinitelyNotNull
        )

    /**
     * This scope with the type parameters, by their ids, standing for the type parameters of the [classScope], the [standingFor],
     * like the type parameters of an extension listed in the body of its receiver class, named like the ones of the class,
     * also not nullable when the ones of the class are, like `T` standing for `A` of `A : Any`,
     * though declared of a nullable bound, which only suppressing the bound violation of the receiver lets it,
     * as `T & Any`, rendered as `A & Any`, does not compile.
     */
    fun withStandingFor(standingFor: Map<Int, KmTypeParameter>, classScope: TypeParameterScope): TypeParameterScope =
        if (standingFor.isEmpty()) this else TypeParameterScope(
            names + standingFor.mapValues { (_, classTypeParameter) -> classTypeParameter.name },
            notNullable + standingFor.filterValues { it.id in classScope.notNullable }.keys,
            isIgnoringDefinitelyNotNull
        )

    /**
     * This scope with the ids of its type parameters renumbered by the [transform], like the ones of an inheriting class,
     * renumbered apart from the ones of its supertypes.
     */
    fun mapIds(transform: (id: Int) -> Int): TypeParameterScope =
        TypeParameterScope(
            names.mapKeys { (id, _) -> transform(id) }, notNullable.mapTo(HashSet(), transform), isIgnoringDefinitelyNotNull
        )

    /**
     * This scope with the type parameters of the [other] one, of distinct ids, like the ones of an inheriting class.
     */
    operator fun plus(other: TypeParameterScope): TypeParameterScope =
        TypeParameterScope(
            names + other.names,
            notNullable + other.notNullable,
            isIgnoringDefinitelyNotNull || other.isIgnoringDefinitelyNotNull
        )

    companion object {

        val EMPTY: TypeParameterScope = TypeParameterScope(emptyMap(), emptySet())

        /**
         * The scope of the type parameters of the [names], whose uses as definitely not nullable, like `T & Any`,
         * are all rendered as just these type parameters, like `T`, for a signature telling apart the overloads,
         * which never differ only by it, as `T & Any` and `T` have the same JVM erasure.
         */
        fun ignoringDefinitelyNotNull(names: Map<Int, String>): TypeParameterScope =
            TypeParameterScope(names, emptySet(), isIgnoringDefinitelyNotNull = true)

        /**
         * The scope of the type parameters of the [names], whose uses as definitely not nullable, like `T & Any`,
         * are all rendered so, regardless of their bounds, for the signatures compared with one another,
         * like the ones of the members and the extensions, which a `T & Any` tells apart, see [ignoringDefinitelyNotNull].
         */
        fun markingDefinitelyNotNull(names: Map<Int, String>): TypeParameterScope = TypeParameterScope(names, emptySet())

    }

}

/**
 * Whether this type refers, if at all, only to the type parameters whose ids the [isKnown] tells.
 */
internal fun KmType.refersOnlyTo(isKnown: (id: Int) -> Boolean): Boolean = when (val classifier = classifier) {
    is KmClassifier.TypeParameter -> isKnown(classifier.id)
    else -> arguments.all { it.type?.refersOnlyTo(isKnown) != false } && outerType?.refersOnlyTo(isKnown) != false
}

/**
 * The type of the class of the metadata [name], like `kotlin/Any`, without type arguments.
 */
internal fun classType(name: String, nullable: Boolean = false): KmType = KmType().also {
    it.classifier = KmClassifier.Class(name)
    it.isNullable = nullable
}

/**
 * The type of the type parameter of the [id].
 */
internal fun typeParameterType(id: Int): KmType = KmType().also { it.classifier = KmClassifier.TypeParameter(id) }

/**
 * This type, but not nullable, as a copy, as the types of the metadata are shared.
 */
internal fun KmType.notNullable(): KmType = copy().also { it.isNullable = false }

/**
 * This type, but nullable, as a copy, as the types of the metadata are shared.
 */
internal fun KmType.nullable(): KmType = copy().also { it.isNullable = true }

/**
 * The ids of the type parameters this type refers to.
 */
internal fun KmType.typeParameterIds(): Sequence<Int> = when (val classifier = classifier) {
    is KmClassifier.TypeParameter -> sequenceOf(classifier.id)
    else -> arguments.asSequence().mapNotNull { it.type }.flatMap { it.typeParameterIds() } +
        (outerType?.typeParameterIds() ?: emptySequence())
}

/**
 * A copy of this type, of the given [arguments], and [outerType], as the types of the metadata are shared.
 */
internal fun KmType.copy(
    arguments: List<KmTypeProjection> = this.arguments,
    outerType: KmType? = this.outerType
): KmType = KmType().also { type ->
    type.classifier = classifier
    type.arguments += arguments
    type.abbreviatedType = abbreviatedType
    type.outerType = outerType
    type.flexibleTypeUpperBound = flexibleTypeUpperBound
    type.isNullable = isNullable
    type.isSuspend = isSuspend
    type.isDefinitelyNonNull = isDefinitelyNonNull
    type.annotations += annotations
}

/**
 * This function with the type arguments of the [substitution] substituted, see [KmType.substituted],
 * and its own type parameters renamed apart from the type parameters the type arguments refer to,
 * named by the [names], by their ids, see [renameApartFrom].
 */
@OptIn(ExperimentalContextParameters::class)
internal fun KmFunction.substituted(substitution: Map<Int, KmType>, names: Map<Int, String>): KmFunction {
    if (substitution.isEmpty()) return this
    return copy(type = { it.substituted(substitution) }).also { function ->
        val types = function.contextParameters.map { it.type } + listOfNotNull(function.receiverParameterType) +
            function.valueParameters.flatMap { listOfNotNull(it.type, it.varargElementType) } + function.returnType
        function.typeParameters.renameApartFrom(types, names)
    }
}

/**
 * This function with the types of its value parameters given by the [type].
 */
internal fun KmFunction.withValueParameterTypes(type: (KmType) -> KmType): KmFunction = copy(valueParameterType = type)

/**
 * This function with each of its types given by the [type].
 */
internal fun KmFunction.withTypes(type: (KmType) -> KmType): KmFunction = copy(type)

/**
 * This function of the [modality], like an abstract member implemented by a Java class.
 */
internal fun KmFunction.withModality(modality: Modality): KmFunction = copy().also { it.modality = modality }

/**
 * This function, its types, but the ones of its value parameters, given by the [type],
 * and the ones of its value parameters given by the [valueParameterType].
 */
@OptIn(ExperimentalContextParameters::class)
private fun KmFunction.copy(
    type: (KmType) -> KmType = { it },
    valueParameterType: (KmType) -> KmType = type
): KmFunction {
    val original = this
    return KmFunction(name).also { function ->
        function.visibility = visibility
        function.modality = modality
        function.kind = kind
        function.isOperator = isOperator
        function.isInfix = isInfix
        function.isInline = isInline
        function.isTailrec = isTailrec
        function.isExternal = isExternal
        function.isSuspend = isSuspend
        function.isExpect = isExpect
        function.hasNonStableParameterNames = hasNonStableParameterNames
        typeParameters.mapTo(function.typeParameters) { it.copy(type) }
        contextParameters.mapTo(function.contextParameters) { it.copy(type) }
        function.receiverParameterType = receiverParameterType?.let(type)
        valueParameters.mapTo(function.valueParameters) { it.copy(valueParameterType) }
        function.returnType = type(original.returnType)
        function.signature = signature
    }
}

/**
 * This property with the type arguments of the [substitution] substituted, see [KmType.substituted].
 */
@OptIn(ExperimentalContextParameters::class)
internal fun KmProperty.substituted(substitution: Map<Int, KmType>, names: Map<Int, String>): KmProperty {
    if (substitution.isEmpty()) return this
    return copy { it.substituted(substitution) }.also { property ->
        val types = property.contextParameters.map { it.type } + listOfNotNull(property.receiverParameterType) +
            property.returnType
        property.typeParameters.renameApartFrom(types, names)
    }
}

/**
 * This property with each of its types given by the [type].
 */
internal fun KmProperty.withTypes(type: (KmType) -> KmType): KmProperty = copy(type)

/**
 * This property of the [modality], like an abstract member implemented by a Java class.
 */
internal fun KmProperty.withModality(modality: Modality): KmProperty = copy { it }.also { it.modality = modality }

/**
 * This property, its types given by the [type].
 */
@OptIn(ExperimentalContextParameters::class)
private fun KmProperty.copy(type: (KmType) -> KmType): KmProperty {
    val original = this
    return KmProperty(name).also { property ->
        property.visibility = visibility
        property.modality = modality
        property.kind = kind
        property.isVar = isVar
        property.isConst = isConst
        property.isLateinit = isLateinit
        property.hasConstant = hasConstant
        property.isExternal = isExternal
        property.isDelegated = isDelegated
        property.isExpect = isExpect
        getter.copyTo(property.getter)
        property.setter = setter?.let { setter -> KmPropertyAccessorAttributes().also { setter.copyTo(it) } }
        property.setterParameter = setterParameter?.copy(type)
        typeParameters.mapTo(property.typeParameters) { it.copy(type) }
        contextParameters.mapTo(property.contextParameters) { it.copy(type) }
        property.receiverParameterType = receiverParameterType?.let(type)
        property.returnType = type(original.returnType)
        property.getterSignature = getterSignature
        property.setterSignature = setterSignature
    }
}

/**
 * Renames these own type parameters of a member, which the [types] of the member refer to,
 * apart from the type parameters of the [names], by their ids, which the [types] refer to as well,
 * like the type parameters of a class inheriting the member, given as type arguments for the ones of its supertype,
 * which would otherwise capture them, like `fun <U1> thenApply(fn: Function<in U, out U1>)`
 * of `fun <U> thenApply(fn: Function<in T, out U>)` of `CompletableFuture<T>`, inherited as `CompletableFuture<U>`.
 * The types refer to the type parameters by their ids, so that only the declarations are renamed.
 */
private fun MutableList<KmTypeParameter>.renameApartFrom(types: List<KmType>, names: Map<Int, String>) {
    val referenced = (types.asSequence() + flatMap { it.upperBounds })
        .flatMap { it.typeParameterIds() }
        .mapNotNullTo(HashSet()) { names[it] }
    if (none { it.name in referenced }) return
    val taken = HashSet(names.values).also { taken -> mapTo(taken) { it.name } }
    replaceAll { typeParameter ->
        if (typeParameter.name !in referenced) return@replaceAll typeParameter
        val name = generateSequence(1) { it + 1 }.map { "${typeParameter.name}$it" }.first { it !in taken }
        taken += name
        KmTypeParameter(name, typeParameter.id, typeParameter.variance).also { renamed ->
            renamed.isReified = typeParameter.isReified
            renamed.upperBounds += typeParameter.upperBounds
        }
    }
}

private fun KmPropertyAccessorAttributes.copyTo(accessor: KmPropertyAccessorAttributes) {
    accessor.visibility = visibility
    accessor.modality = modality
    accessor.isNotDefault = isNotDefault
    accessor.isExternal = isExternal
    accessor.isInline = isInline
}

private fun KmTypeParameter.copy(type: (KmType) -> KmType): KmTypeParameter =
    KmTypeParameter(name, id, variance).also { typeParameter ->
        typeParameter.isReified = isReified
        upperBounds.mapTo(typeParameter.upperBounds, type)
    }

private fun KmValueParameter.copy(type: (KmType) -> KmType): KmValueParameter =
    KmValueParameter(name).also { parameter ->
        parameter.type = type(this.type)
        parameter.varargElementType = varargElementType?.let(type)
        parameter.declaresDefaultValue = declaresDefaultValue
        parameter.isCrossinline = isCrossinline
        parameter.isNoinline = isNoinline
    }
