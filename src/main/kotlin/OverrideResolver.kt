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
import org.objectweb.asm.signature.SignatureReader
import org.objectweb.asm.signature.SignatureVisitor
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.lang.invoke.MethodHandles
import java.lang.invoke.MethodType
import java.lang.reflect.GenericArrayType
import java.lang.reflect.MalformedParameterizedTypeException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.TypeVariable
import java.lang.reflect.WildcardType
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.metadata.ClassKind
import kotlin.metadata.KmClass
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmFunction
import kotlin.metadata.KmProperty
import kotlin.metadata.KmType
import kotlin.metadata.KmTypeParameter
import kotlin.metadata.KmVariance
import kotlin.metadata.Modality
import kotlin.metadata.Visibility
import kotlin.metadata.declaresDefaultValue
import kotlin.metadata.isDefinitelyNonNull
import kotlin.metadata.isInner
import kotlin.metadata.isNullable
import kotlin.metadata.isSuspend
import kotlin.metadata.kind
import kotlin.metadata.modality
import kotlin.metadata.jvm.JvmMethodSignature
import kotlin.metadata.jvm.getterSignature
import kotlin.metadata.jvm.hasMethodBodiesInInterface
import kotlin.metadata.jvm.moduleName
import kotlin.metadata.jvm.setterSignature
import kotlin.metadata.jvm.signature
import kotlin.metadata.visibility
import java.lang.reflect.Type as JavaType
import org.objectweb.asm.Type as AsmType

/**
 * Tells whether a member of a Kotlin class overrides a member of its supertypes.
 *
 * The members are compared at the Kotlin level, like the Kotlin compiler does:
 * by name, context parameter, receiver and value parameter types, with the type arguments of the supertypes
 * substituted along the whole supertype hierarchy, and read from the Kotlin metadata
 * (from the `.kotlin_builtins` declarations for the built-in types, like `Any` or `MutableList`).
 * Thanks to that the JVM representation, like the value class name mangling,
 * the `Continuation` parameter of suspend functions, the getter names of properties,
 * or the JVM names of the built-in members, like `charAt` for `CharSequence.get`, are irrelevant.
 *
 * Only Java supertypes are reflected, or read from their class files when they cannot be loaded,
 * and their methods are matched by the erasure of the parameter types,
 * as the nullability and the mutability of their types are not known in Kotlin,
 * except for a primitive type, which is not nullable.
 * A Java type mapped to a Kotlin built-in type, like `java.util.List`, is replaced with the built-in type.
 *
 * The overridable members of the supertypes are collected once per class, and the declarations are read once per class,
 * both kept in bounded caches of the least recently used ones,
 * so that a long-lived resolver over a large classpath does not keep the declarations of every class ever resolved,
 * as long as the classes are looked up through a bounded cache as well.
 * What is computed while a class lookup fails maybe only for now, see [transientFailures], is not cached.
 * The classes are looked up by their Kotlin class names, the located ones, see [Owner],
 * when they are relocated with the checked class, like by shading,
 * or as its dependencies, which its class file refers to by the relocated names, see [relocation].
 * This class is thread-safe.
 *
 * @param classLoader the class loader of the introspected classes, telling which classes have their own class files.
 * @param loadClassByMetadataName loads a class by its Kotlin class name, like `java/util/Map.Entry`,
 *   through the [classLoader], unless it cannot be loaded.
 * @param loadKmClassByMetadataName reads the Kotlin metadata of a class by its Kotlin class name, if it is a Kotlin class,
 *   also of one which cannot be loaded, but whose class file can still be read.
 * @param readClassBytesByMetadataName reads the class file of a class by its Kotlin class name, like `com/example/Foo.DefaultImpls`,
 *   through the [classLoader], without loading the class, so also of one which cannot be loaded,
 *   or `null` if there is no such class file.
 * @param unloadableClassBytesByMetadataName the class file of a class which cannot be loaded, by its Kotlin class name,
 *   as read when looking the class up, or `null` if the class can be loaded, or its class file cannot be read.
 * @param transientFailures the failures of the functions above which might be transient, like after a linkage error,
 *   which might not happen again, as marked on the current thread.
 * @param builtinClasses the declarations of the Kotlin built-in types, by their Kotlin class name, like `kotlin/collections/List`.
 * @param builtinTypes the JVM classes of the Kotlin built-in types, by their fully qualified Kotlin name.
 */
@OptIn(ExperimentalContextParameters::class)
internal class OverrideResolver(
    private val classLoader: ClassLoader,
    private val loadClassByMetadataName: (String) -> Class<*>?,
    private val loadKmClassByMetadataName: (String) -> KmClass?,
    private val readClassBytesByMetadataName: (String) -> ByteArray?,
    private val unloadableClassBytesByMetadataName: (String) -> ByteArray?,
    private val transientFailures: TransientFailures,
    private val builtinClasses: () -> Map<String, KmClass>,
    builtinTypes: Map<String, kotlin.reflect.KClass<*>>
) {

    /**
     * A class whose members are checked, declared by the [kmClass], found by its located [name], see [locatedNameOf],
     * differing from the metadata name when the class is relocated, like by shading, which does not rewrite its metadata,
     * see [Relocation].
     */
    class Owner(val kmClass: KmClass, val name: String = kmClass.name) {

        internal val relocation: Relocation? = Relocation.of(kmClass.name, name)

    }

    /**
     * A type of a member parameter, resolved in the context of the class whose members are checked.
     */
    private sealed interface MemberType

    /**
     * @param nullable `null` for a type coming from Java, which can be seen in Kotlin as both nullable and not.
     * @param isJavaPrimitive whether this is a Java primitive type, seen in Kotlin as not nullable,
     *   unlike a Kotlin type substituted for a Java type variable, also not nullable, but flexible in Kotlin.
     * @param isRaw whether this is a raw supertype of a Java class, like `Base` in `class Mid extends Base`,
     *   whose type variables, or type parameters of a Kotlin `Base`, are erased to their bounds,
     *   unlike a type with unknown type arguments.
     *   A class file whose generic signatures are stripped, like by R8 or ProGuard without `-keepattributes Signature`,
     *   looks raw as well, so that a type variable of its generic supertype is erased to its bound too,
     *   and a real override of `Base<String>.process(x: String)` through such a shrunk `Mid` is not told,
     *   while matching it through an unknown type would mark any overload of `process` as an override.
     * @param unlocatedName the name the Kotlin metadata would refer to this type by, see [Relocation.unlocated],
     *   if it might be relocated, like a Java type argument of a relocated Java supertype, named by its JVM name,
     *   matched by either name, as a type of a package starting like the relocation prefix might not be relocated.
     * @param isJavaAnnotated whether this is a type coming from Java of the nullability its annotation tells,
     *   like the nested `List` of a bound `List<@NonNull List<String>>`, still of either mutability and variance, see [typesMatch].
     */
    private data class ClassType(
        val name: String,
        val arguments: List<TypeArgument> = emptyList(),
        val nullable: Boolean? = false,
        val outer: ClassType? = null,
        val isJavaPrimitive: Boolean = false,
        val isRaw: Boolean = false,
        val unlocatedName: String? = null,
        val isJavaAnnotated: Boolean = false
    ) : MemberType {
        val isFlexible: Boolean get() = nullable == null
    }

    /**
     * A type parameter, of the checked class (`C<id>`), or of the checked function (`F<index>`).
     *
     * @param erasure the name of the class this type parameter is erased to, or `null` if unknown.
     * @param unlocatedErasure the name the Kotlin metadata would refer to the [erasure] by, see [Relocation.unlocated],
     *   if it might be relocated, like the bound of a type variable of a Java method of a relocated class,
     *   matched by either name, like the [ClassType.unlocatedName].
     * @param isNullableBounded whether the type parameter is of nullable bounds only, like `T`, or `T : CharSequence?`,
     *   so that `T & Any` is another type, unlike of `T : CharSequence`, if told, of a Kotlin one, see [nullableBounded].
     * @param isDefinitelyNonNull whether this is the definitely not nullable type of a type parameter of nullable bounds,
     *   like `T & Any`, or a type variable of a Java class annotated not null, like the `@NonNull E` of `List<@NonNull E>`
     *   given a Kotlin type parameter, which kotlinc tells apart from the type parameter itself, see [typesMatch].
     */
    private data class TypeParameterType(
        val key: String,
        val nullable: Boolean?,
        val erasure: String?,
        val unlocatedErasure: String? = null,
        val isNullableBounded: Boolean = false,
        val isDefinitelyNonNull: Boolean = false
    ) : MemberType {

        /**
         * Whether this is a type parameter of the checked function, rather than of the checked class.
         */
        val isOfFunction: Boolean get() = key.startsWith('F')

    }

    /**
     * A type which cannot be resolved, like a type argument of a raw Java type,
     * therefore matching any other type.
     */
    private data object UnknownType : MemberType

    /**
     * @param variance `null` for a star projection.
     */
    private data class TypeArgument(val variance: KmVariance?, val type: MemberType)

    /**
     * Whether a member of a supertype is visible to the class whose members are checked, so that it can be overridden.
     *
     * An internal member is visible only within its module, or within a friend module, like the test module of the main one.
     * The module name in the metadata does not tell the module apart, as unrelated modules might share it,
     * like the default `main` of plain kotlinc without `-module-name`, or a Gradle project name, like `core`,
     * so the JVM method of the member, mangled with its module name, like `reset$core`, is the evidence:
     * the overriding class declares it, either as its own override in the same module,
     * or as the bridge to its own override, whose JVM name is mangled with its own module name,
     * or not mangled at all for a public override.
     */
    private sealed interface MemberVisibility {

        /**
         * A member visible wherever it is inherited, like a public or protected one.
         */
        data object Visible : MemberVisibility

        /**
         * An internal member without a mangled JVM method, like a `@PublishedApi` one,
         * whose override cannot be told by the JVM methods, as a class of any module declares its JVM method,
         * when it has a member of the same signature.
         * In a final class, the modality of the member is the evidence, as only an override is open there,
         * unless marked open in vain, and a final one is not an override, unless marked `final override` in vain.
         * Otherwise it is visible only for a module of the same name, assumed to be the same module,
         * as two unrelated modules of the same name cannot be told apart then,
         * so that the override from a friend module, of another name, is not told.
         */
        data class Unmangled(val isSameModuleName: Boolean) : MemberVisibility

        /**
         * An internal member with a mangled [jvmMethod], visible if the overriding class declares the [jvmMethod]:
         * as its own override in the same module, or as the bridge to its own override in a friend module,
         * which is the only trace of a friend module.
         * When the JVM methods of the overriding class can be neither read nor reflected, the [jvmMethod] alone
         * is still resolved, see [Overridables.resolvedOwnerDeclares], unless a type of its descriptor cannot be loaded either,
         * or the class is relocated; in a final class only a declared one counts, as the bridge might be shrunk.
         * When a shrinker, like R8, removed the JVM method of the overriding member, the bridge might be removed too,
         * and when the [jvmMethod] cannot be resolved, the bridge cannot be seen,
         * so that the modality of the member is the evidence in a final class instead, like for an [Unmangled] one,
         * while a friend-module override in a class which is not final is not told.
         *
         * @param jvmMethod the JVM name followed by the descriptor of the member.
         * @param isSameModuleName whether the module of the member has the same name as the one of the overriding class,
         *   the evidence when the JVM methods of the overriding class do not tell otherwise in a class which is not final:
         *   when the [jvmMethod] can be neither read, nor reflected, nor resolved, or when the overriding member is shrunk;
         *   a module of the same name is likely the same module,
         *   while for a module of another name an override is claimed only on evidence.
         */
        data class Mangled(val jvmMethod: String, val isSameModuleName: Boolean) : MemberVisibility
    }

    /**
     * A member of a supertype, which can be overridden.
     *
     * @param isJava whether the member is a Java method, matched by the erasure of its parameter types.
     * @param isPlatform whether the member is a Java method of a platform class, like `Throwable.toString()`,
     *   also of the JVM type of a built-in type, like `java.util.List.sort`, which a shrinker never removes,
     *   so that it is no evidence for a shrunk override, see [shrunkOverridden],
     *   nor are the Java methods of an application overriding it, see [shrinkableJava].
     * @param declaresDefaultValues the indices of the value parameters declaring a default value,
     *   which only a Kotlin function can.
     * @param key the key of a member of a Kotlin supertype, see [memberKey], telling which one is overridden.
     * @param javaKey the key of a Java method, see [javaMemberKey], telling which one is overridden, and its primitive types.
     * @param primitives whether each value parameter of a member of a Kotlin supertype is of a primitive type on the JVM,
     *   see [jvmPrimitives], or `null` if not told, see [primitivesMatch].
     * @param typeParameterBounds the bounds of each type parameter of a function, or `null` if not told,
     *   like of a Java method of a class which cannot be loaded, see [boundsMatch].
     * @param boundNullabilities the nullability of each of the [typeParameterBounds] of a Java method, which an override
     *   has to declare, see [javaBounds], or `null` of a platform type, declared either way,
     *   told apart from the type, which stays the one of Java, like a collection type both mutable and read-only.
     * @param platformBounds the [typeParameterBounds] of a Java method which are type variables of its class, platform types
     *   of the type arguments given for them, by the indices of the type parameter and of its bound: declared of either nullability,
     *   like the `CharSequence!` of `T extends E` of a `Base<CharSequence>`, but otherwise as given, like a `List<String>`,
     *   which is no `MutableList<String>`, unlike a `List<String>` of Java.
     */
    private class Overridable(
        val contexts: List<MemberType> = emptyList(),
        val receiver: MemberType?,
        val parameters: List<MemberType>,
        val typeParameterCount: Int,
        val isJava: Boolean,
        val isPlatform: Boolean = false,
        val visibility: MemberVisibility = MemberVisibility.Visible,
        val declaresDefaultValues: Set<Int> = emptySet(),
        val key: String? = null,
        val javaKey: String? = null,
        val primitives: List<Boolean>? = null,
        val typeParameterBounds: List<List<MemberType>>? = null,
        val boundNullabilities: List<List<Boolean?>> = emptyList(),
        val platformBounds: Set<Pair<Int, Int>> = emptySet()
    )

    /**
     * @param readOwnerJvmMethods reads the JVM methods of the owner class, as names followed by descriptors,
     *   or `null` if they can be neither read nor reflected;
     *   only needed to tell a shrunk member or a friend module, so read lazily, once, see [FinalOnce],
     *   and again after a transient failure, which might happen after the overridables are cached.
     * @param hiddenPlatformFunctions the Java methods of the JVM types of the built-in types hidden from their members,
     *   like `toArray` of the collection types, or `clone()` and `finalize()` of `Object`, by their names,
     *   only telling the overrides of platform methods by the Java methods of an application, see [shrinkableJava].
     * @param relocation the relocation of the classes the owner class refers to, see [relocation].
     * @param resolveOwnerJvmMethod tells whether the owner class declares a JVM method, as a name followed by a descriptor,
     *   when its JVM methods can be neither read nor reflected, see [declaresResolvedJvmMethod],
     *   the outcome not final after a transient failure.
     * @param kotlinSupertypes the names of the supertypes of each Kotlin class walked, by its name, see [isSubclass].
     * @param locatedSupertypes the names the supertypes walked are found by, other than the ones the Kotlin metadata
     *   refers to them by, by these names, see [locatedName].
     * @param apartCopies the names the copies of Kotlin classes are found by which Java supertypes name, walked apart from the class
     *   of their metadata name, see [isApartCopy].
     * @param missingSupertype the metadata name of the first class of the supertypes walked which kotlinc cannot find,
     *   see [missingSupertype].
     * @param anyMembersOverridden the names of the members of `kotlin.Any` overridden by a class of the supertypes walked,
     *   or all of them, when one of these classes is no Kotlin class, or has several supertypes, see [callableAnyMembers].
     * @param comparesOwnerJvmMethods whether the JVM methods of the owner class are compared with the JVM signatures of its metadata,
     *   as it refers to relocated classes, or might, see [collectOverridables], which only then tells a JVM method of no member,
     *   see [isShrunk], so that a class which nothing suggests relocated is told as if they were not compared.
     * @param comparesOwnerJvmMethodsUnrelocated whether they would be compared also if the class referred to no relocated class,
     *   see [mightBeRelocated]; when not, a JVM method of no member naming a Kotlin class which tells that it is not the one
     *   of a member does not keep the member from being a shrunk override, as it does not in the class which is not relocated.
     */
    private class Overridables(
        val relocation: Relocation?,
        val substitution: Map<Int, MemberType>,
        val functions: Map<String, List<Overridable>>,
        val properties: Map<String, List<Overridable>>,
        val hiddenPlatformFunctions: Map<String, List<Overridable>>,
        private val readOwnerJvmMethods: FinalOnce<OwnerJvmMethods?>,
        val kotlinSupertypes: Map<String, List<String>> = emptyMap(),
        val locatedSupertypes: Map<String, String> = emptyMap(),
        val apartCopies: Set<String> = emptySet(),
        val missingSupertype: String? = null,
        val anyMembersOverridden: Set<String> = emptySet(),
        val comparesOwnerJvmMethods: Boolean = false,
        val comparesOwnerJvmMethodsUnrelocated: Boolean = comparesOwnerJvmMethods,
        private val resolveOwnerJvmMethod: (String) -> TransientFailures.Outcome<Boolean?>
    ) {

        /**
         * Whether the Kotlin class of the [name] is a subclass of the one of the [supertypeName], as walked, see [kotlinSupertypes].
         */
        fun isSubclass(name: String, supertypeName: String): Boolean {
            val visited = HashSet<String>()
            val pending = ArrayDeque(kotlinSupertypes[name].orEmpty())
            while (pending.isNotEmpty()) {
                val supertype = pending.removeFirst()
                if (supertype == supertypeName) return true
                if (visited.add(supertype)) pending += kotlinSupertypes[supertype].orEmpty()
            }
            return false
        }

        val ownerJvmMethods: Set<String>? get() = readOwnerJvmMethods.value?.methods

        /**
         * These overridables, with the JVM methods of the owner class read by [readOwnerJvmMethods] instead,
         * like from its class file read only after they are collected, see [collectOverridables].
         */
        fun withOwnerJvmMethods(
            readOwnerJvmMethods: FinalOnce<OwnerJvmMethods?>,
            comparesOwnerJvmMethods: Boolean,
            comparesOwnerJvmMethodsUnrelocated: Boolean = comparesOwnerJvmMethods
        ): Overridables = Overridables(
            relocation, substitution, functions, properties, hiddenPlatformFunctions, readOwnerJvmMethods, kotlinSupertypes,
            locatedSupertypes, apartCopies, missingSupertype, anyMembersOverridden, comparesOwnerJvmMethods,
            comparesOwnerJvmMethodsUnrelocated, resolveOwnerJvmMethod
        )

        /**
         * These overridables, with the JVM methods of the owner class compared with the JVM signatures of its metadata,
         * see [comparesOwnerJvmMethods], telling whether they would be compared also [unrelocated],
         * see [comparesOwnerJvmMethodsUnrelocated].
         */
        fun comparingOwnerJvmMethods(unrelocated: Boolean): Overridables =
            withOwnerJvmMethods(readOwnerJvmMethods, comparesOwnerJvmMethods = true, comparesOwnerJvmMethodsUnrelocated = unrelocated)

        /**
         * The final outcomes of [resolvedOwnerDeclares], computed once, as the overridables are cached.
         */
        private val resolvedOwnerJvmMethods = ConcurrentHashMap<String, TransientFailures.Outcome<Boolean?>>()

        /**
         * Whether the owner class declares the [jvmMethod], as a name followed by a descriptor,
         * told by resolving the [jvmMethod] alone, when the [ownerJvmMethods] can be neither read nor reflected,
         * or `null` if it cannot be told.
         */
        fun resolvedOwnerDeclares(jvmMethod: String): Boolean? {
            resolvedOwnerJvmMethods[jvmMethod]?.let { return it.value }
            val outcome = resolveOwnerJvmMethod(jvmMethod)
            if (outcome.isFinal) resolvedOwnerJvmMethods[jvmMethod] = outcome
            return outcome.value
        }

        /**
         * The [ownerJvmMethods], as the class file names them, by their shapes, see [methodShape] and [isShrunk].
         */
        val ownerLocatedJvmMethodsByShape: Map<String, List<String>>? get() = readOwnerJvmMethods.value?.locatedByShape

        /**
         * The [ownerJvmMethods] which are neither synthetic, nor bridges, as the class file names them, by their shapes,
         * see [methodShape] and [hasOwnerJvmMethodOfNoMember].
         */
        val ownerDeclaredJvmMethodsByShape: Map<String, List<String>>? get() = readOwnerJvmMethods.value?.declaredByShape

        /**
         * The results of [shrinkableJava] by the function names, computed once, as the overridables are cached.
         */
        val shrinkableJava = ConcurrentHashMap<String, List<Overridable>>()

        /**
         * The final results of [hasOwnerJvmMethodOfNoMember] by the JVM methods, computed once, as the overridables are cached,
         * while it is checked for each member of the shape, looking up the classes the JVM methods name.
         */
        val ownerJvmMethodsOfNoMember = ConcurrentHashMap<String, Boolean>()
    }

    /**
     * The JVM [methods] of a class whose members are checked, as names followed by descriptors, see [jvmMethods],
     * also as the Kotlin metadata would name them, when the class refers to relocated classes, see [Relocation.unlocatedDescriptor].
     *
     * @param located the JVM methods as the class file names them.
     * @param declared the ones the class declares, as its class file names them, which are neither synthetic, nor bridges,
     *   see [hasOwnerJvmMethodOfNoMember].
     */
    private class OwnerJvmMethods(val methods: Set<String>, located: Set<String>, declared: Set<String>) {

        // grouped once, and only when needed, as the overridables are cached
        val locatedByShape: Map<String, List<String>> by lazy { located.groupBy { methodShape(it) } }

        val declaredByShape: Map<String, List<String>> by lazy { declared.groupBy { methodShape(it) } }

    }

    /**
     * A declaration of a supertype: Kotlin, Java, or both for a Kotlin built-in type
     * whose JVM type contributes Java members, like `Throwable.fillInStackTrace`.
     */
    private class Declaration(
        val kotlin: KmClass?,
        val java: Class<*>?,
        val hiddenJavaMethods: Set<String> = emptySet(),
        val javaClassFile: JavaClassFile? = null
    ) {
        val isFound: Boolean get() = kotlin != null || java != null || javaClassFile != null
    }

    /**
     * A Java class which cannot be loaded, like when its supertype is missing from the classpath,
     * as read from its class file.
     *
     * @param internalName the internal name of the class, like `com/example/Outer${'$'}Nested`.
     * @param signature the generic signature of the class, telling its type variables and generic supertypes.
     * @param superName the internal name of the superclass, like `java/lang/Object`.
     * @param interfaces the internal names of the interfaces.
     */
    private class JavaClassFile(
        val internalName: String,
        val methods: List<DeclaredMethod>,
        val signature: String?,
        val superName: String?,
        val interfaces: List<String>
    ) {
        val packageName: String get() = internalName.substringBeforeLast('/', "").replace('/', '.')
    }

    /**
     * The owner of the overridables, by its name, and whether it is the declaration of a built-in type,
     * which might be incomplete, unlike the declaration of the class file of the same name, like of `KClass`.
     */
    private data class OwnerKey(val name: String, val isBuiltin: Boolean)

    // collecting the overridables never requests other overridables, and finding a declaration never requests
    // another declaration, so that neither computation requests its own key, which the BoundedCache forbids
    private val overridablesCache = BoundedCache<OwnerKey, Overridables>(capacity = 256)

    // the declarations of the supertypes of the recently resolved classes, shared between their hierarchies
    private val declarationCache = BoundedCache<String, Declaration>(capacity = 1024)

    /**
     * The cached value of the [key], computed and cached unless a transient failure happens meanwhile on this thread,
     * like of a lookup of a class the computed value is built from.
     * A value which is not cached is marked as a transient failure,
     * also when received from the computation of another thread,
     * so that the computation requesting it is not cached either.
     */
    private fun <K : Any, V> BoundedCache<K, V>.getOrPutUnlessTransient(key: K, compute: () -> V): V {
        val computed = getOrCompute(key) {
            val failureCount = transientFailures.count()
            val value = compute()
            BoundedCache.Computed(value, isCacheable = transientFailures.count() == failureCount)
        }
        if (!computed.isCacheable) transientFailures.mark()
        return computed.value
    }

    /**
     * Whether the standard library classes the [classLoader] defines have class files served as resources,
     * unlike the ones of an in-memory class loader of a compiler or a scripting host.
     */
    private val servesStdlibClassFiles: Boolean by lazy { classLoader.hasClassFile("kotlin.KotlinVersion") }

    /**
     * Whether this class is a platform class, like `java.lang.Throwable`, which is not shrunk with an app:
     * defined by the bootstrap or the platform class loader, or of a JDK module of the boot layer
     * defined by the application class loader, like `jdk.compiler`, told by its name,
     * as an app module of a jlink image is a system module as well.
     */
    private val Class<*>.isPlatformClass: Boolean
        get() = this.classLoader.let { it == null || it === platformClassLoader } ||
            this.module.let { module ->
                module.layer === ModuleLayer.boot() && (module.name.startsWith("java.") || module.name.startsWith("jdk."))
            }

    private val platformClassLoader: ClassLoader? = ClassLoader.getPlatformClassLoader()

    /**
     * The overridable Java methods of `Object`, by their names, also the ones which are no members of `Any`,
     * like `clone()` and `finalize()`, telling the overrides of platform methods, see [shrinkableJava].
     */
    private val objectMethods: Map<String, List<Overridable>> by lazy {
        javaMethods(Any::class.java, ownerPackage = "", JavaSubstitution(emptyList()))
            .groupBy({ (name, _) -> name }, { (_, method) -> method })
    }

    /**
     * The Kotlin class names of the built-in types, like `kotlin/collections/Map.Entry`,
     * mapped to their JVM classes.
     */
    private val builtinJavaClasses: Map<String, Class<*>> = builtinTypes.entries
        // Nothing is represented by java.lang.Void, which is not Nothing when used in Java
        .filter { (name, kClass) -> !kClass.java.isArray && kClass.java.name != name && name != "kotlin.Nothing" }
        .associate { (name, kClass) -> kotlinClassName(name) to kClass.java }

    /**
     * JVM class names mapped to the Kotlin class names of the built-in types,
     * the mutable collection types are chosen, as Java collections are mutable.
     */
    private val javaToKotlinNames: Map<String, String> = buildMap {
        builtinJavaClasses.entries
            .sortedBy { (name, _) -> name.substringAfterLast('/').startsWith("Mutable") }
            .forEach { (name, javaClass) -> put(javaClass.name, name) }
        primitiveNames.forEach { (javaName, kotlinName) -> put(javaName, kotlinName) }
    }

    /**
     * An override of a supertype function.
     *
     * @param inheritedDefaultValues the indices of the value parameters inheriting a default value
     *   from an overridden function, directly or through other overrides, as an override cannot declare its own.
     */
    class FunctionOverride(val inheritedDefaultValues: Set<Int>)

    /**
     * The override of a supertype function by the [function], or `null` if it overrides none.
     * The whole supertype hierarchy is matched, so that the declaration of an inherited default value is found
     * also through intermediate overrides.
     * The [function] of a Java method of the [jvmDescriptor] is matched like a Java method, see [overriddenMembers].
     */
    fun override(owner: Owner, function: KmFunction, jvmDescriptor: String? = null): FunctionOverride? =
        override(owner, function, jvmDescriptor, withDefaultValues = true)

    /**
     * Whether the [function] overrides a supertype function, like [override], without matching all of them.
     */
    fun isOverride(owner: Owner, function: KmFunction, jvmDescriptor: String? = null): Boolean =
        override(owner, function, jvmDescriptor, withDefaultValues = false) != null

    /**
     * @param withDefaultValues whether to match all the overridden functions for their inherited default values,
     *   otherwise the first one tells that the [function] is an override, without default values.
     */
    private fun override(owner: Owner, function: KmFunction, jvmDescriptor: String?, withDefaultValues: Boolean): FunctionOverride? {
        val overridables = overridables(owner)
        val candidates = overridables.functions[function.name] ?: return null
        val signature = overridables.signature(function, jvmDescriptor)
        val matching = overridables.ofPrimitives(candidates.filter { it.matches(signature) }, signature, owner, function.name)
        val overridden = matching.asSequence().filter { overridables.isVisible(it, owner.kmClass, function.modality) }
            .ifEmpty {
                val evidence = matching.ifEmpty { overridables.shrinkableJava(function.name) }
                overridables.shrunkOverridden(evidence, owner.kmClass, function.modality, function.signature)
            }
        return when {
            !withDefaultValues -> if (overridden.any()) noDefaultValues else null
            else -> overridden.toList().takeIf { it.isNotEmpty() }
                ?.let { FunctionOverride(inheritedDefaultValues(it, signature)) }
        }
    }

    private val noDefaultValues = FunctionOverride(emptySet())

    /**
     * The types of a function checked for overriding, resolved in the context of its class,
     * whose [relocation] tells the names the classes of the types are found by, see [variancesMatch].
     *
     * @param jvmPrimitives whether each parameter of a Java method is of a primitive type on the JVM, see [primitivesMatch].
     * @param typeParameterBounds the bounds of each type parameter of a Kotlin function, see [boundsMatch],
     *   or `null` of a Java method, which overrides by the erasures of its parameter types, like on the JVM.
     */
    private class FunctionSignature(
        val contexts: List<MemberType>,
        val receiver: MemberType?,
        val parameters: List<MemberType>,
        val typeParameterCount: Int,
        val isSuspend: Boolean,
        val relocation: Relocation?,
        val jvmPrimitives: List<Boolean>? = null,
        val typeParameterBounds: List<List<MemberType>>? = null
    )

    /**
     * The signature of the [function], of the platform types of Java, see [platform], when it is the one of a Java method
     * of the [jvmDescriptor], telling the primitive types of its parameters on the JVM, see [primitivesMatch],
     * its Kotlin classes matched also by the names their metadata tells, see [kotlinNamed].
     */
    private fun Overridables.signature(function: KmFunction, jvmDescriptor: String? = null): FunctionSignature {
        val typeParameters = memberTypeParameters(function.typeParameters, substitution)
        fun type(type: KmType) =
            kotlinType(type, substitution, typeParameters).let { memberType ->
                when {
                    jvmDescriptor == null -> memberType
                    // only a class whose supertype is found by another name than the one of the metadata might take relocated classes
                    relocation == null && locatedSupertypes.isEmpty() -> memberType.platform()
                    else -> memberType.platform().kotlinNamed()
                }
            }
        return FunctionSignature(
            contexts = function.contextParameters.map { type(it.type) },
            receiver = function.receiverParameterType?.let { type(it) },
            parameters = function.valueParameters.map { type(it.type) },
            typeParameterCount = function.typeParameters.size,
            isSuspend = function.isSuspend,
            relocation = relocation,
            jvmPrimitives = jvmDescriptor?.let { jvmPrimitives(it) },
            typeParameterBounds = if (jvmDescriptor != null) null else {
                function.typeParameters.map { typeParameter -> typeParameter.upperBounds.map { type(it) } }
            }
        )
    }

    /**
     * This type of a Java method as a platform type of Java, of either nullability, also its type arguments,
     * like the `E!` of the `add(E)` of a subclass of `java.util.ArrayList<E>`, or the `(Mutable)List<String!>!` of `List<String>`.
     */
    private fun MemberType.platform(): MemberType = when (this) {
        is ClassType -> copy(nullable = null, arguments = arguments.map { TypeArgument(it.variance, it.type.platform()) })
        is TypeParameterType -> copy(nullable = null)
        UnknownType -> this
    }

    /**
     * This type of a Java method, its classes named by their JVM names, with each Kotlin class matched also by the name
     * its own metadata tells, see [ClassType.unlocatedName], when it is another one, like `lib/Event` of `shaded/lib/Event`,
     * relocated, like by shading, which does not rewrite the metadata, with the Java class of the method,
     * which a member of a relocated Kotlin supertype, overridden by the method, still takes by the name of the metadata.
     */
    private fun MemberType.kotlinNamed(): MemberType = when (this) {
        is ClassType -> copy(
            arguments = arguments.map { it.copy(type = it.type.kotlinNamed()) },
            outer = outer?.kotlinNamed() as ClassType?,
            unlocatedName = unlocatedName ?: kotlinNameOf(name)?.takeIf { it != name }
        )
        else -> this
    }

    private fun Overridable.matches(signature: FunctionSignature, onlyKnownTypes: Boolean = false): Boolean = matches(
        signature.contexts, signature.receiver, signature.parameters, signature.typeParameterCount, signature.isSuspend,
        signature.relocation, onlyKnownTypes, signature.typeParameterBounds
    )

    /**
     * The indices of the value parameters declaring a default value in the [overridden] functions.
     * As an unknown type, like a type parameter of a supertype whose type argument cannot be reflected, matches any type,
     * a sibling overload, which is not overridden, like `f(x: T, y: Int = 0)` of `f(x: String, y: Int)`, might be matched too,
     * so the default values are taken only from the functions matching on the known types, if there are any.
     * This might drop a real default value inherited through a supertype which cannot be told,
     * like one whose type argument refers to a class missing from the classpath,
     * when another overridden function, like `f(x: String, y: Int)` of an interface, matches on the known types,
     * as omitting a default value is preferred over claiming a false one, which would not compile when omitted.
     */
    private fun inheritedDefaultValues(overridden: List<Overridable>, signature: FunctionSignature): Set<Int> {
        if (overridden.all { it.declaresDefaultValues.isEmpty() }) return emptySet()
        val matchingKnownTypes = if (overridden.size == 1) overridden else overridden.filter {
            !it.isJava && it.matches(signature, onlyKnownTypes = true)
        }
        return matchingKnownTypes.ifEmpty { overridden }.flatMapTo(HashSet()) { it.declaresDefaultValues }
    }

    /**
     * The name the class of the [metadataName], a supertype of the [owner], or of its supertypes, is found by,
     * like when collecting the overridable members, see [foundDeclaration]: its located name, when relocated with the [owner],
     * or as a dependency of it, like by shading, see [relocation], or as the class file of a Kotlin class extending it tells,
     * see [Overridables.locatedSupertypes], or `null` if it is not known to be relocated,
     * or found by the [metadataName], or by no name.
     */
    fun locatedName(owner: Owner, metadataName: String): String? {
        val overridables = overridables(owner)
        overridables.locatedSupertypes[metadataName]?.let { return it }
        val (name, declaration) = foundDeclaration(overridables.relocation, metadataName)
        return name.takeIf { it != metadataName && declaration.isFound }
    }

    /**
     * The name the Kotlin metadata refers to the class of the [jvmName] by, like a supertype of a Java supertype of the [owner]:
     * the one the Kotlin class found there is named by its own metadata, which a relocation does not rewrite,
     * like `lib/Event` of the `Event` of the root package, whose names are never translated back,
     * as a class of the root package might not be relocated, also when the [owner] refers to no relocated class at all,
     * like a Java supertype of a library, whose own dependency is relocated,
     * and a class of the root package, like `Event` itself, when the [owner] is relocated there,
     * or else the name its relocation tells, see [Relocation.unlocated], like of a Java class,
     * or the [jvmName], if it is not known to be relocated.
     */
    fun unlocatedName(owner: Owner, jvmName: String): String =
        kotlinNameOf(jvmName) ?: overridables(owner).relocation?.unlocated(jvmName) ?: jvmName

    /**
     * The name the Kotlin class found by the [jvmName] is named by in its own metadata, which a relocation does not rewrite,
     * like `lib/Event` of `shaded/lib/Event`, or `null` if no Kotlin class is found there, or it is a class never relocated,
     * like a built-in type, or a JDK class.
     */
    private fun kotlinNameOf(jvmName: String): String? = jvmName.takeIf { it.isRelocatable }?.let { declaration(it).kotlin?.name }

    /**
     * Whether the class of the [jvmName], which a Java supertype of the [owner], or of its supertypes, names,
     * is a copy of a Kotlin class walked apart from the class of its metadata name, see [apartCopies], javaNamedCopy,
     * like s3/X of lib/X, so that the members of both are inherited.
     */
    fun isApartCopy(owner: Owner, jvmName: String): Boolean = jvmName in overridables(owner).apartCopies

    /**
     * The metadata name of a class of the supertypes of the [owner] which kotlinc cannot find, like `lib/X` missing from the classpath,
     * or `null` if there is none: kotlinc rejects every call on an instance of the [owner] then,
     * with `cannot access 'lib.X' which is a supertype of …`, while the class found in its place by another name,
     * a copy, like s3/X of lib/X, which a Java supertype names, or which the class file of a copy names, is not the one kotlinc looks up,
     * unlike a class relocated with the [owner], or with a Kotlin supertype which is no copy.
     */
    fun missingSupertype(owner: Owner): String? = overridables(owner).missingSupertype

    /**
     * The names of the members of `kotlin.Any` kotlinc still calls on an instance of the [owner] whose supertype it cannot find,
     * see [missingSupertype]: `toString()` and `hashCode()`, unless overridden by a class of its supertypes,
     * but only along a single path of Kotlin classes, each of one supertype, to the missing one, like `Q2 : Q`, `Q : lib.X`,
     * while kotlinc rejects them with `cannot access 'lib.X' which is a supertype of …`, like `equals(x)` always,
     * through a class of several supertypes, also `Q : lib.X, Any()`, or `I : lib.X, Comparable<I>`, or a Java class —
     * neither the supertypes of the [owner] itself, nor the members it overrides, like the ones of a data class, are told.
     */
    fun callableAnyMembers(owner: Owner): Set<String> = ANY_MEMBERS_CALLABLE - overridables(owner).anyMembersOverridden

    /**
     * Whether the classes the [owner] refers to are known to be relocated, see [unlocatedName].
     */
    fun isRelocated(owner: Owner): Boolean = overridables(owner).relocation != null

    /**
     * The located name, see [Relocation.located], of the class of the [metadataName] by the [relocation],
     * or `null` if it is not known to be relocated, like a built-in type, or a JDK class, which are never relocated.
     */
    private fun located(relocation: Relocation?, metadataName: String): String? =
        relocation?.takeIf { metadataName !in builtinClasses() && !metadataName.startsWith("java/") }?.located(metadataName)

    /**
     * The name the class of the [metadataName] might be found by in the root package, see [Relocation.locatedInRootPackage].
     */
    private fun rootLocated(relocation: Relocation?, metadataName: String): String? =
        relocation?.takeIf { metadataName !in builtinClasses() && !metadataName.startsWith("java/") }
            ?.locatedInRootPackage(metadataName)

    /**
     * The keys, see [memberKey], of the functions of the Kotlin supertypes of the [owner] which its [function] overrides,
     * or would override, if it is not declared as an override, along the whole supertype hierarchy,
     * the ones matching on the known types, if there are any, see [inheritedDefaultValues].
     * The [function] of a Java method of the [jvmDescriptor] takes the platform types of Java, see [platform],
     * matched regardless of their nullability, like the `E!` of the `add(E)` of a subclass of `java.util.ArrayList<E>`,
     * and overrides only the functions of the same primitive types on the JVM, which the Kotlin types do not tell,
     * like the `Int` of both `int` and `Integer`, so that neither `put(Integer)` overrides `put(key: Int)`,
     * nor `put(int)` the `put(t: T)` of `GenericPut<Integer>`, taking `Object`, see [primitivesMatch].
     */
    fun overriddenMembers(owner: Owner, function: KmFunction, jvmDescriptor: String? = null): Set<String> {
        val overridables = overridables(owner)
        val candidates = overridables.functions[function.name] ?: return emptySet()
        val signature = overridables.signature(function, jvmDescriptor)
        val overridden = overridables.ofPrimitives(candidates.filter { it.key != null && it.matches(signature) }, signature, owner, function.name)
            .filter { overridables.isVisible(it, owner.kmClass, function.modality) }
        // an unknown type matches any type, so a sibling overload, which is not overridden, might be matched too,
        // like for the inheritedDefaultValues, the ones matching on the known types are taken, if there are any
        val matchingKnownTypes = if (overridden.size <= 1) overridden else overridden.filter {
            it.matches(signature, onlyKnownTypes = true)
        }
        return matchingKnownTypes.ifEmpty { overridden }.mapTo(HashSet()) { it.key!! }
    }

    /**
     * The keys, see [javaMemberKey], of the methods of the Java supertypes of the [owner], also of the JVM types
     * of the built-in types, like `java.lang.Throwable#printStackTrace(Ljava/io/PrintStream;)V`,
     * which its [function] overrides, or would override, if it is not declared as an override,
     * matched like the Java members are, see [typesMatch], regardless of the nullability of a platform type,
     * which an override declares either way, like `PrintStream` or `PrintStream?` of `PrintStream!`,
     * and with the type arguments of the supertypes substituted, like `Consumer<in String>` of `Consumer<? super T>`
     * of `java.lang.Iterable<T>`, implemented as `Iterable<String>`,
     * and, of a [function] of a Java method of the [jvmDescriptor], by the primitive types on the JVM,
     * which the Kotlin types do not tell, like the `Int` of both `int` and `@NotNull Integer`,
     * so that `put(int, Integer)` does not override `put(Integer, Integer)`, see [overriddenMembers].
     */
    fun overriddenJavaMembers(owner: Owner, function: KmFunction, jvmDescriptor: String? = null): Set<String> {
        val overridables = overridables(owner)
        val candidates = overridables.functions[function.name] ?: return emptySet()
        val signature = overridables.signature(function, jvmDescriptor)
        return overridables.ofPrimitives(candidates.filter { it.matches(signature) }, signature, owner, function.name)
            .filter { it.javaKey != null && overridables.isVisible(it, owner.kmClass, function.modality) }
            .mapTo(HashSet()) { it.javaKey!! }
    }

    /**
     * The [matching] members of the primitive types of a Java method on the JVM, see [primitivesMatch],
     * but the ones a Kotlin subclass declares again, of other primitive types, which the Java method does not override,
     * and which hides them from it, like the `put(t: T)` of `GenericPut<Integer>`, taking `Object`, of `put(Integer)`,
     * when `IntPut : GenericPut<Int>` declares it again as `override fun put(t: Int)`, taking `int`,
     * and the ones of other primitive types which a Kotlin class above the [owner] joins with one of them, of the [name],
     * into one member taking the types of the latter, see [joinPick], like the `put(t: T)` of `GenericPut<Int>`
     * of `abstract class Y : JavaBase(), GenericPut<Int>`, whose Java superclass gives `Integer` to another one,
     * declared first, so that a `put(Integer)` of a Java subclass of `Y` overrides the joined member.
     */
    private fun Overridables.ofPrimitives(
        matching: List<Overridable>,
        signature: FunctionSignature,
        owner: Owner,
        name: String
    ): List<Overridable> {
        val (kept, other) = matching.partition { it.primitivesMatch(signature) }
        if (other.isEmpty()) return kept
        // given a primitive type where the Java method takes a boxed one, like Int of put(Integer), not the other way round
        fun Overridable.isPrimitiveForBoxed(): Boolean {
            val javaPrimitives = signature.jvmPrimitives ?: return false
            val own = primitives?.takeIf { it.size <= javaPrimitives.size } ?: return false
            return own.indices.all { own[it] || !javaPrimitives[javaPrimitives.size - own.size + it] }
        }
        val (joined, notJoined) = if (kept.isEmpty()) emptyList<Overridable>() to other else {
            other.partition { overridable ->
                overridable.isPrimitiveForBoxed() && kept.any { isJoinPickedOver(owner, name, it, overridable) }
            }
        }
        val redeclaring = notJoined.mapNotNull { it.key?.substringBefore('#') }
        return kept.filter { overridable ->
            val className = overridable.key?.substringBefore('#') ?: return@filter true
            redeclaring.none { isSubclass(it, className) }
        } + joined
    }

    /**
     * Whether a Java class above the Kotlin class [join], not an interface, declares a method of the name and the number of parameters
     * of the [method],
     * like the `put(Integer)` of `JavaBase` of `abstract class Y : JavaBase(), GenericPut<Int>`, which implements the members
     * it overrides there, a member apart from the one given a primitive type, see [isJoinPickedOver].
     */
    private fun inheritsJavaMethod(join: Class<*>, method: Method): Boolean {
        val visited = HashSet<Class<*>>()
        val pending = ArrayDeque(listOfNotNull(join.superclass) + join.interfaces)
        while (pending.isNotEmpty()) {
            val type = pending.removeFirst()
            if (!visited.add(type) || type.isJdkClass) continue
            if (!type.isInterface && !type.isAnnotationPresent(Metadata::class.java) && type.declaredMethods.any {
                    it.name == method.name && it.parameterCount == method.parameterCount && !it.isBridge && !it.isSynthetic
                }
            ) {
                return true
            }
            pending += listOfNotNull(type.superclass) + type.interfaces
        }
        return false
    }

    /**
     * Whether a Kotlin class above the [owner], the nearest one inheriting both, joins the members [picked] and [other],
     * of the [name], into one member taking the types of [picked], see [joinPick], as their JVM methods tell.
     */
    private fun isJoinPickedOver(owner: Owner, name: String, picked: Overridable, other: Overridable): Boolean = reflectedValue(default = false) {
        fun classOf(overridable: Overridable) = (overridable.key ?: overridable.javaKey)?.substringBefore('#')?.let(loadClassByMetadataName)
        val pickedClass = classOf(picked) ?: return@reflectedValue false
        val otherClass = classOf(other) ?: return@reflectedValue false
        val ownerClass = loadClassByMetadataName(owner.kmClass.name) ?: return@reflectedValue false
        fun methodOf(type: Class<*>, overridable: Overridable) = type.declaredMethods.firstOrNull {
            it.name == name && !it.isBridge && it.parameterCount == overridable.parameters.size + listOfNotNull(overridable.receiver).size
        }
        val pickedMethod = methodOf(pickedClass, picked) ?: return@reflectedValue false
        val otherMethod = methodOf(otherClass, other) ?: return@reflectedValue false
        val visited = HashSet<Class<*>>()
        val pending = ArrayDeque(listOfNotNull(ownerClass.superclass) + ownerClass.interfaces)
        while (pending.isNotEmpty()) {
            val type = pending.removeFirst()
            if (!visited.add(type)) continue
            if (type.isAnnotationPresent(Metadata::class.java) && pickedClass.isAssignableFrom(type) && otherClass.isAssignableFrom(type)) {
                return@reflectedValue type != pickedClass && type != otherClass && joinPick(type, pickedMethod, otherMethod) == pickedMethod &&
                    !inheritsJavaMethod(type, pickedMethod)
            }
            pending += listOfNotNull(type.superclass) + type.interfaces
        }
        false
    }

    /**
     * Whether the parameters of this member are of the primitive types on the JVM of the ones of a Java method,
     * the [FunctionSignature.jvmPrimitives], position by position, the value parameters of a Kotlin member matched with the last ones,
     * or the [signature] is not of a Java method, or the primitive types of this member are not told.
     */
    private fun Overridable.primitivesMatch(signature: FunctionSignature): Boolean {
        val javaPrimitives = signature.jvmPrimitives ?: return true
        val primitives = primitives ?: javaKey?.let { jvmPrimitives(it.substring(it.indexOf('(', it.indexOf('#')))) } ?: return true
        return primitives.size <= javaPrimitives.size && javaPrimitives.takeLast(primitives.size) == primitives
    }

    /**
     * Whether each value parameter of the Kotlin [function] is of a primitive type on the JVM, see [jvmPrimitives],
     * as the compiler matching a Java method sees it, with the substituted [parameters]:
     * also the one of a type parameter given a not nullable primitive type by Kotlin, like the `put(t: T)` of `IntPut : GenericPut<Int>`,
     * erased to `Object`, which a Java `put(int)` implements, unlike a `put(Integer)`, see [primitivesMatch],
     * but not the one given by Java, like by `GenericPut<Integer>`, of a flexible type, nor a nullable one, like of `GenericPut<Int?>`.
     */
    private fun substitutedJvmPrimitives(function: KmFunction, parameters: List<MemberType>): List<Boolean> =
        jvmPrimitives(function).mapIndexed { index, isPrimitive ->
            isPrimitive || function.valueParameters.getOrNull(index)?.let { parameter ->
                val type = parameters[index]
                parameter.varargElementType == null && parameter.type.classifier is KmClassifier.TypeParameter &&
                    type is ClassType && type.nullable == false && type.name in PRIMITIVE_CLASS_NAMES
            } == true
        }

    /**
     * The keys of the properties of the Kotlin supertypes of the [owner] which its [property] overrides,
     * like the [overriddenMembers] of a function.
     */
    fun overriddenMembers(owner: Owner, property: KmProperty): Set<String> {
        val overridables = overridables(owner)
        return overriddenProperties(owner.kmClass, overridables, property).mapNotNullTo(HashSet()) { it.key }
    }

    private fun overriddenProperties(owner: KmClass, overridables: Overridables, property: KmProperty): List<Overridable> {
        val signature = overridables.signature(property)
        return overridables.properties[property.name].orEmpty().filter {
            it.matches(signature) && overridables.isVisible(it, owner, property.modality)
        }
    }

    /**
     * The types of a property checked for overriding, resolved in the context of its class, like a [FunctionSignature].
     */
    private class PropertySignature(
        val contexts: List<MemberType>,
        val receiver: MemberType?,
        val typeParameterCount: Int,
        val relocation: Relocation?
    )

    private fun Overridables.signature(property: KmProperty): PropertySignature {
        val typeParameters = memberTypeParameters(property.typeParameters, substitution)
        return PropertySignature(
            contexts = property.contextParameters.map { kotlinType(it.type, substitution, typeParameters) },
            receiver = property.receiverParameterType?.let { kotlinType(it, substitution, typeParameters) },
            typeParameterCount = property.typeParameters.size,
            relocation = relocation
        )
    }

    private fun Overridable.matches(signature: PropertySignature): Boolean = matches(
        signature.contexts, signature.receiver, emptyList(), signature.typeParameterCount, isSuspend = false,
        signature.relocation
    )

    /**
     * The Kotlin class name of the built-in type which the JVM class named like `java.util.List` is mapped to,
     * like `kotlin/collections/MutableList`, the mutable collection types chosen, as Java collections are mutable,
     * or `null` if it is not mapped.
     */
    fun builtinNameOfJavaClass(javaName: String): String? = javaToKotlinNames[javaName]

    /**
     * The Kotlin class names of the direct supertypes of the Java class named like `com/example/Base`,
     * which cannot be loaded, like when its own supertype is missing from the classpath, as read from its class file,
     * like when collecting the overridable members, see [collectOverridables],
     * mapped to the built-in types, like `java/util/List` to `kotlin/collections/MutableList`,
     * or none, if it is not such a class, or its class file cannot be read.
     */
    fun unloadableJavaSupertypeNames(name: String): List<String> {
        val classFile = declaration(name).javaClassFile ?: return emptyList()
        return (listOfNotNull(classFile.superName) + classFile.interfaces).map { objectType(it).name }
    }

    fun isOverride(owner: Owner, property: KmProperty): Boolean {
        val overridables = overridables(owner)
        val signature = overridables.signature(property)
        val matching = overridables.properties[property.name].orEmpty().filter { it.matches(signature) }
        if (matching.any { overridables.isVisible(it, owner.kmClass, property.modality) }) return true
        // a property of a Kotlin supertype without metadata is known only by its JVM getter,
        // which a private or a @JvmField property does not have, and which might be renamed or mangled
        val getter = property.getterSignature?.takeIf { property.visibility.isOverridable }
        val javaGetters = getter?.let { overridables.functions[it.name] }.orEmpty().filter { it.isJava }
        // a Java method taking other parameters than the receiver is not a getter
        val evidence = matching.ifEmpty {
            getter?.let { overridables.shrinkableJava(it.name) }.orEmpty().filter {
                it.parameters.size == (if (property.receiverParameterType != null) 1 else 0)
            }
        }
        return (getter != null && javaGetters.any { it.matches(signature) && overridables.isGetterOverriding(it, getter) }) ||
            overridables.shrunkOverridden(evidence, owner.kmClass, property.modality, property.getterSignature).any()
    }

    /**
     * Whether the [getter] of a property of the owner overrides the Java method [javaGetter] of its name, on the JVM:
     * of the same JVM descriptor, or, returning another type, bridged by the owner, see [Overridables.ownerJvmMethods],
     * unlike the `getTitle()I` of a `val title: Int` next to the `String getTitle()` of a Java superclass,
     * which the compiler treats as unrelated, a primitive type never being bridged,
     * while a getter whose bridge cannot be told is still taken to override.
     */
    private fun Overridables.isGetterOverriding(javaGetter: Overridable, getter: JvmMethodSignature): Boolean {
        val descriptor = javaGetter.javaKey?.substringAfter('#')?.removePrefix(getter.name) ?: return true
        if (descriptor == getter.descriptor || descriptor.substringBefore(')') != getter.descriptor.substringBefore(')')) return true
        val isPrimitive = descriptor.substringAfter(')').length == 1 || getter.descriptor.substringAfter(')').length == 1
        return !isPrimitive && ownerJvmMethods?.contains(getter.name + descriptor) != false
    }

    /**
     * Whether the [overridable] member is visible to the [owner] declaring a member of the [modality], see [MemberVisibility],
     * checked only after matching the signature, as it might read the class file of the owner.
     *
     * @param isShrunk whether the JVM method of the member of the [owner] is removed, see [isShrunk],
     *   so that the JVM methods of the [owner] might not tell a mangled [overridable] either.
     */
    private fun Overridables.isVisible(
        overridable: Overridable,
        owner: KmClass,
        modality: Modality,
        isShrunk: Boolean = false
    ): Boolean =
        when (val visibility = overridable.visibility) {
            MemberVisibility.Visible -> true
            is MemberVisibility.Unmangled ->
                if (owner.modality == Modality.FINAL) {
                    modality != Modality.FINAL
                } else {
                    visibility.isSameModuleName
                }
            is MemberVisibility.Mangled -> {
                // the JVM method resolved alone is not needed for a shrunk member, told only by the JVM methods read,
                // and in a final class it only confirms an override, as the bridge might be shrunk, the modality telling then
                val declaresJvmMethod = ownerJvmMethods?.contains(visibility.jvmMethod) ?: if (isShrunk) null else {
                    resolvedOwnerDeclares(visibility.jvmMethod)?.takeIf { it || owner.modality != Modality.FINAL }
                }
                when {
                    declaresJvmMethod == true -> true
                    (isShrunk || declaresJvmMethod == null) && owner.modality == Modality.FINAL -> modality != Modality.FINAL
                    declaresJvmMethod == false && !isShrunk -> false
                    else -> visibility.isSameModuleName
                }
            }
        }

    /**
     * The [evidence] members which a member of the [modality] of the [owner], overriding no visible supertype member,
     * is still taken to override, as its JVM method, the [signature], is shrunk, see [isShrunk],
     * telling also the default values the member inherits from them, or none, if it is not taken for an override.
     * The evidence are the supertype members of the same signature, if there are any,
     * otherwise the Java ones of the same name, including the ones of a Kotlin supertype without metadata,
     * as the overridden JVM method might be removed by a shrinker as well,
     * while the members of a Kotlin supertype are known by its metadata, whether shrunk or not,
     * and the ones of a platform class, or overriding one, are never shrunk, see [shrinkableJava].
     * A member is the evidence only if it is visible to the [owner], see [isVisible],
     * so that an internal member of another module does not make a member of the same signature an override.
     * The JVM methods of the [owner] are read only when an evidence member is visible, or is a mangled internal one.
     */
    private fun Overridables.shrunkOverridden(
        evidence: List<Overridable>,
        owner: KmClass,
        modality: Modality,
        signature: JvmMethodSignature?
    ): Sequence<Overridable> {
        val visible = evidence.asSequence().filter { isVisible(it, owner, modality, isShrunk = true) }
        return if (visible.any() && isShrunk(signature, owner)) visible else emptySequence()
    }

    /**
     * The Java supertype members of the function [name] which a shrinker might remove,
     * the evidence for a shrunk override when no member of the same signature is known, see [shrunkOverridden]:
     * neither the ones of a platform class, see [Overridable.isPlatform],
     * nor the ones of an application class overriding a platform member, like `toString()` of a Java exception,
     * which are kept as long as the platform member is, so that they prove no override of a same-name overload either.
     */
    private fun Overridables.shrinkableJava(name: String): List<Overridable> =
        shrinkableJava.getOrPut(name) {
            val candidates = functions[name].orEmpty()
            val platform = candidates.filter { it.isPlatform } + hiddenPlatformFunctions[name].orEmpty()
            candidates.filter { member ->
                member.isJava && !member.isPlatform && platform.none { it.isOverriddenByJava(member) }
            }
        }

    /**
     * Whether this platform member is overridden by the Java [method], matched by the erasures of its parameter types,
     * a generic one also by a method which is not, as Java allows; an unknown erasure matches none,
     * so that a Java method is no evidence only when it surely overrides a platform member.
     */
    private fun Overridable.isOverriddenByJava(method: Overridable): Boolean =
        contexts.isEmpty() && receiver == null && parameters.size == method.parameters.size &&
            (method.typeParameterCount == typeParameterCount || method.typeParameterCount == 0) &&
            parameters.zip(method.parameters).all { (overridden, overriding) ->
                val erasure = erasure(overridden)
                erasure != null && erasure == erasure(overriding) &&
                    // an int is erased to the same Kotlin class as an Integer,
                    // while a type variable, erased to Object, is overridden by Object in a raw override
                    overridden.isJavaPrimitive == overriding.isJavaPrimitive
            }

    private val MemberType.isJavaPrimitive: Boolean get() = (this as? ClassType)?.isJavaPrimitive == true

    /**
     * Whether the JVM method of a member, declared in the metadata, has been removed from the class file of its owner,
     * like by R8, so that it cannot be told from an overload of a supertype member,
     * which is then assumed to be overridden, as one of the same signature, or a Java one of the same name, is known,
     * see [shrunkOverridden].
     * A member whose owner JVM methods can be neither read nor reflected is not considered shrunk,
     * and neither is one next to a JVM method of its shape, see [methodShape], which is the JVM method of no member of the [owner],
     * see [hasOwnerJvmMethodOfNoMember], like the one of a `@JvmOverloads` or a `@JvmStatic` function,
     * of other classes of the same simple names: the class still declares a JVM method of this very shape,
     * so the member is as likely an overload which is not used, removed alone, as an override removed with the member it overrides,
     * while a false override is worse than one which is not told.
     * Such a JVM method is told only when the JVM methods are compared with the JVM signatures of the metadata anyway,
     * see [Overridables.comparesOwnerJvmMethods], as they were paired with the members before, also when of no member,
     * so that a member of a class which nothing suggests relocated stays a shrunk override next to it.
     * Neither is a member shrunk next to a JVM method of its shape naming its classes by other names, each of a Kotlin class
     * telling the name of the metadata by its own metadata, see [kotlinNameOf], also when nothing else tells a relocation,
     * like of a class file referring to no relocated supertype, while a JVM method naming a Kotlin class which tells another name,
     * like `p/lib/sub/Event` of a `@JvmOverloads` function next to the member taking `p/lib/Event`, is not the relocated one of the member.
     */
    private fun Overridables.isShrunk(signature: JvmMethodSignature?, owner: KmClass): Boolean {
        val method = signature?.toString() ?: return false
        val methods = ownerJvmMethods ?: return false
        if (method in methods) return false
        val relocation = relocation
        val classNames = methodClassNames(method)
        val signatures = owner.jvmSignatures().toHashSet()
        // the JVM methods of the shape, with the names the Kotlin classes they name tell by their own metadata,
        // which a relocation does not rewrite, also when nothing else tells the relocation, like p/app/shaded/p/ext/Event of p/ext/Event,
        // or that it is another class of the same simple name, like p/lib/sub/Event, not p/lib/Event relocated there;
        // the own JVM method of another member, as the metadata names it, is told as before, by the relocation alone
        val jvmMethods = ownerLocatedJvmMethodsByShape?.get(methodShape(method)).orEmpty().map { jvmMethod ->
            val jvmClassNames = methodClassNames(jvmMethod)
            val isSignature = jvmMethod in signatures
            ShapedJvmMethod(
                jvmClassNames,
                kotlinNames = jvmClassNames.map { jvmName -> if (isSignature) null else kotlinNameOf(jvmName)?.let { internalNameOf(it) } },
                isOfMember = isSignature || (relocation != null && relocation.unlocatedDescriptor(jvmMethod) in signatures)
            )
        }
        if (comparesOwnerJvmMethods && hasOwnerJvmMethodOfNoMember(method, owner)) {
            // unless the JVM methods would not be compared without the relocation, and each JVM method of no member names
            // a relocated Kotlin class telling that it is not the one of the member, so that the member is told as without relocation;
            // a class telling the very name it is found by tells nothing, as it might be the original one of that name,
            // found before the class relocated there, like p/lib/Event before p/lib/sub/Event relocated to p/lib/
            val isToldApart = !comparesOwnerJvmMethodsUnrelocated && jvmMethods.filter { !it.isOfMember }.all { jvmMethod ->
                classNames.indices.any { index ->
                    jvmMethod.kotlinNames[index].let { it != null && it != classNames[index] && it != jvmMethod.classNames[index] }
                }
            }
            if (!isToldApart) return false
        }
        // a JVM method of a relocated class file of the same shape, its class types each named as in the metadata,
        // or by a name the relocation might have given it, like of an overload whose types differ only by the packages,
        // which the relocation cannot tell apart, might be the relocated one, so the member is not taken for a shrunk one
        return jvmMethods.none { jvmMethod ->
            fun names(jvmNames: List<String>) = classNames.indices.all { index ->
                val metadataName = classNames[index]
                when (val kotlinName = jvmMethod.kotlinNames[index]) {
                    null -> relocation?.mightBeRelocated(metadataName, jvmNames[index]) ?: (jvmNames[index] == metadataName)
                    else -> kotlinName == metadataName
                }
            }
            // also as the metadata would name the classes of the JVM method, see OwnerJvmMethods
            names(jvmMethod.classNames) || (relocation != null && names(jvmMethod.classNames.map { relocation.unlocated(it) }))
        }
    }

    /**
     * A JVM method of the shape of a member whose JVM method is removed, see [isShrunk], by its [classNames], see [methodClassNames],
     * with the [kotlinNames] the Kotlin classes found by them tell by their own metadata, see [kotlinNameOf], `null` for another class,
     * and whether it [isOfMember], the JVM method of another member, as the metadata, or the relocation, names it.
     */
    private class ShapedJvmMethod(val classNames: List<String>, val kotlinNames: List<String?>, val isOfMember: Boolean)

    /**
     * Whether the [owner] class declares a JVM method of the shape of the [method], see [methodShape], the JVM signature of a member
     * which the class does not declare, see [isShrunk], which is surely the JVM method of none of its members:
     * neither of a member whose JVM signature, as the metadata tells, see [jvmSignatures], it is, also when named by the relocation,
     * nor of any other one of this shape, whose classes it would name against the names
     * the JVM methods of the members name them by, see [KnownNames], like `on(Lp/ext/Event;Lp/lib/sub/Event;)V`
     * of `on(Lp/lib/Event;Lp/ext/Event;)V`, next to `on(Lp/ext/Event;Lp/lib/Event;)V` declared as the metadata tells,
     * or else there are more such JVM methods than the members they might be the ones of,
     * while the [method] itself is surely the one of none of the JVM methods of its shape, likewise.
     * A JVM method which might still be the one of the [method], its classes relocated in a way which is not told,
     * like `on(LEvent;)V` of `on(Lp/lib/Event;)V`, tells nothing,
     * and neither does a synthetic one, nor a bridge, which are the JVM methods of no member either way.
     */
    private fun Overridables.hasOwnerJvmMethodOfNoMember(method: String, owner: KmClass): Boolean {
        ownerJvmMethodsOfNoMember[method]?.let { return it }
        val failureCount = transientFailures.count()
        val hasJvmMethodOfNoMember = findsOwnerJvmMethodOfNoMember(method, owner)
        if (transientFailures.count() == failureCount) ownerJvmMethodsOfNoMember[method] = hasJvmMethodOfNoMember
        return hasJvmMethodOfNoMember
    }

    /**
     * Computes [hasOwnerJvmMethodOfNoMember], see there.
     */
    private fun Overridables.findsOwnerJvmMethodOfNoMember(method: String, owner: KmClass): Boolean {
        val shape = methodShape(method)
        val declared = ownerDeclaredJvmMethodsByShape ?: return false
        if (shape !in declared) return false
        val signatures = owner.jvmSignatures().toHashSet()
        val known = KnownNames()
        val declaredSignatures = HashSet<String>()
        val unknownJvmMethods = declared.getValue(shape).toMutableList()
        declared.values.forEach { jvmMethods ->
            jvmMethods.forEach { jvmMethod ->
                val signature = jvmMethod.takeIf { it in signatures } ?: relocation?.unlocatedDescriptor(jvmMethod)?.takeIf { it in signatures }
                if (signature != null) {
                    known.add(methodClassNames(signature), methodClassNames(jvmMethod))
                    declaredSignatures += signature
                    unknownJvmMethods -= jvmMethod
                }
            }
        }
        if (unknownJvmMethods.isEmpty()) return false
        val classNames = methodClassNames(method)
        val unknownClassNames = unknownJvmMethods.map { methodClassNames(it) }
        known.addKotlinClasses(unknownJvmMethods, signatures)
        if (unknownClassNames.any { !known.contradicts(classNames, it) }) return false
        // fewer members than the JVM methods of the shape which might be theirs leave one of them the JVM method of no member
        val undeclaredClassNames = signatures.filter { it !in declaredSignatures && methodShape(it) == shape }.map { methodClassNames(it) }
        return undeclaredClassNames.count { names -> unknownClassNames.any { !known.contradicts(names, it) } } < unknownClassNames.size
    }

    /**
     * @param relocation the relocation of the classes the overriding class refers to, see [variancesMatch].
     * @param onlyKnownTypes whether an unknown type matches no type, except for a star projection,
     *   only applying to a Kotlin member, as a Java one is matched by the erasures.
     * @param typeParameterBounds the bounds of each type parameter of the overriding Kotlin function, if told,
     *   which have to be the ones of this member, see [boundsMatch], a value parameter of a type parameter
     *   of a Java method matching then the one of the type parameter at its position, whatever their erasures,
     *   see [functionTypeParametersMatch].
     */
    private fun Overridable.matches(
        contexts: List<MemberType>,
        receiver: MemberType?,
        parameters: List<MemberType>,
        typeParameterCount: Int,
        isSuspend: Boolean,
        relocation: Relocation?,
        onlyKnownTypes: Boolean = false,
        typeParameterBounds: List<List<MemberType>>? = null
    ): Boolean {
        if (this.typeParameterCount != typeParameterCount) return false
        val areBoundsTold = this.typeParameterBounds != null && typeParameterBounds != null
        if (areBoundsTold && !boundsMatch(this, this.typeParameterBounds, typeParameterBounds, relocation)) return false
        if (isJava) {
            // a Java method has no context parameters, so it is not overridden by a member having them,
            // even if they are its parameters on the JVM, which also applies to a Kotlin supertype without metadata,
            // as it cannot be told from a Java one, so that a real override of its member with context parameters
            // is not told, while matching the context parameters as leading JVM parameters would mark a member
            // with a context parameter as an override of a real Java method taking it, like Consumer<Ctx>.accept
            if (contexts.isNotEmpty()) return false
            // on the JVM, the receiver is the first parameter, and a suspend function takes a trailing Continuation
            val jvmParameters = listOfNotNull(receiver) + parameters +
                if (isSuspend) listOf(ClassType("kotlin/coroutines/Continuation")) else emptyList()
            return this.parameters.size == jvmParameters.size &&
                this.parameters.zip(jvmParameters).all { (overridden, overriding) ->
                    (if (areBoundsTold) functionTypeParametersMatch(overridden, overriding) else null)
                        ?: (erasuresMatch(overridden, overriding) && !isNullableGivenByKotlin(overridden, overriding))
                }
        }
        if ((this.receiver == null) != (receiver == null)) return false
        if (this.parameters.size != parameters.size) return false
        if (this.contexts.size != contexts.size) return false
        fun typesMatch(overridden: MemberType, overriding: MemberType) =
            typesMatch(overridden, overriding, relocation, onlyKnownTypes)
        return this.contexts.zip(contexts).all { (overridden, overriding) -> typesMatch(overridden, overriding) } &&
            (this.receiver == null || typesMatch(this.receiver, receiver!!)) &&
            this.parameters.zip(parameters).all { (overridden, overriding) -> typesMatch(overridden, overriding) }
    }

    /**
     * Whether a value parameter of a Java method, [overridden], and the one of a Kotlin function, [overriding],
     * are of the type parameters of their functions at the same position, of bounds told to be the same, see [boundsMatch],
     * whatever they are erased to, like the `T` of `fun <T> two(x: T) where T : Comparable<T>, T : CharSequence`,
     * erased to `Comparable`, and the one of `<T extends CharSequence & Comparable<T>> void two(T)`, erased to `CharSequence`,
     * also as the elements of arrays, like of `T[]`, or `T...`, and `Array<T>`, or `vararg xs: T`,
     * and of the same nullability, when the Java method tells it, see [javaTypeVariableParameterNullability],
     * like the `T` of a class, or of a method, marked by `@NullMarked`, which `x: T?` does not override,
     * nor `xs: Array<T?>`, or `xs: Array<T>?`, its `T[]`, unlike a platform type,
     * or `null` if either is no such type, matched by its erasure then, see [erasuresMatch].
     */
    private fun functionTypeParametersMatch(overridden: MemberType, overriding: MemberType): Boolean? {
        fun isOfNullability(nullable: Boolean?, overridingNullable: Boolean?) =
            nullable == null || overridingNullable == null || nullable == overridingNullable
        return when {
            overridden is TypeParameterType && overriding is TypeParameterType && overridden.isOfFunction && overriding.isOfFunction ->
                overridden.key == overriding.key && isOfNullability(overridden.nullable, overriding.nullable)
            overridden is ClassType && overriding is ClassType && overridden.name == "kotlin/Array" && overriding.name == "kotlin/Array" ->
                overridden.arguments.singleOrNull()?.type?.let { element ->
                    overriding.arguments.singleOrNull()?.type?.let { functionTypeParametersMatch(element, it) }
                }?.let { it && isOfNullability(overridden.nullable, overriding.nullable) }
            else -> null
        }
    }

    /**
     * Whether the type parameters of the Kotlin [function] of the [owner] tell it as an override of the Java method
     * of the [javaKey], see [javaMemberKey], of a supertype of the [owner]: of the same bounds, see [boundsMatch],
     * and taking them where the method does, see [functionTypeParametersMatch], or `null` if not told,
     * like of a method which is not overridable, or of a function which is not generic,
     * so that a function of the same signature as rendered, or on the JVM, neither of which tells the bounds,
     * is told apart from an override of the method by the same rules, like `fun <T> sort(x: T) where T : Comparable<T>, T : Any`
     * next to `<T extends Comparable<T>> void sort(T)`, an overload of it,
     * also of the function of a Kotlin supertype of the [key], see [memberKey], when not [isJava],
     * like `fun <T : CharSequence> sort(x: T)` next to `fun <T : Comparable<T>> sort(x: T)`.
     */
    fun typeParametersTellOverride(owner: Owner, function: KmFunction, key: String, isJava: Boolean = true): Boolean? {
        if (function.typeParameters.isEmpty()) return null
        val overridables = overridables(owner)
        val overridable = overridables.functions[function.name]?.firstOrNull { (if (isJava) it.javaKey else it.key) == key } ?: return null
        val bounds = overridable.typeParameterBounds ?: return null
        val signature = overridables.signature(function)
        val overridingBounds = signature.typeParameterBounds ?: return null
        return boundsMatch(overridable, bounds, overridingBounds, overridables.relocation) &&
            (overridable.parameters.size != signature.parameters.size ||
                overridable.parameters.zip(signature.parameters).all { (overridden, overriding) ->
                    functionTypeParametersMatch(overridden, overriding) != false
                })
    }

    /**
     * Whether the type parameters of an [overriding] Kotlin function are of the bounds of the ones of the [overridden] member,
     * position by position, as kotlinc 2.4.21 requires of an override: of the same bounds, in any order,
     * like `where T : Comparable<T>, T : CharSequence` of `<T extends CharSequence & Comparable<T>>`,
     * a platform type of Java being of either nullability, like the `Comparable<T>!` of `T : Comparable<T>?`,
     * also the type argument given for a type variable of the class of the Java method, where it bounds one of the method,
     * like the `CharSequence!` of `T extends E` of a `Base<CharSequence>`, overridden by `T : CharSequence?`,
     * see [Overridable.platformBounds], unlike a bound the Java method tells, annotated, or marked by `@NullMarked`,
     * see [Overridable.boundNullabilities], which the override has to declare so,
     * and no bound being `Any?`, so that neither `fun <T : CharSequence> sort(x: T)`, nor `fun <T : X> sort(x: T)`
     * of a type parameter `X` of the class, whatever its own bound, nor `fun <T> sort(x: T) where T : Comparable<T>, T : Any`,
     * overrides `fun <T : Comparable<T>> sort(x: T)`, each an overload of it.
     */
    private fun boundsMatch(
        overridable: Overridable,
        overridden: List<List<MemberType>>,
        overriding: List<List<MemberType>>,
        relocation: Relocation?
    ): Boolean = overridden.size == overriding.size && overridden.indices.all { index ->
        val nullabilities = overridable.boundNullabilities
        val bounds = overridden[index].ifEmpty { noBounds }
        val overridingBounds = overriding[index].ifEmpty { noBounds }
        fun MemberType.isOfNullability(isNullable: Boolean?) = isNullable == null || when (this) {
            is ClassType -> nullable == null || nullable == isNullable
            is TypeParameterType -> nullable == null || nullable == isNullable
            UnknownType -> true
        }
        // a platform type of a type argument which is not nullable is declared either way, also definitely not nullable,
        // like the Y & Any of `T : Y & Any` for the `T extends E` of a Java class not marked, given Y
        fun MemberType.asDeclared(bound: MemberType): MemberType = when {
            this is ClassType && bound is ClassType && bound.nullable == false -> copy(nullable = false)
            this is TypeParameterType && bound is TypeParameterType && bound.nullable == false ->
                copy(nullable = false, isDefinitelyNonNull = bound.isDefinitelyNonNull)
            else -> this
        }
        fun matches(boundIndex: Int, overridingBound: MemberType): Boolean {
            val bound = bounds[boundIndex]
            val declared = if ((index to boundIndex) in overridable.platformBounds) overridingBound.asDeclared(bound) else overridingBound
            return typesMatch(bound, declared, relocation, onlyKnownTypes = false) &&
                overridingBound.isOfNullability(nullabilities.getOrNull(index)?.getOrNull(boundIndex))
        }
        bounds.indices.all { boundIndex -> overridingBounds.any { matches(boundIndex, it) } } &&
            overridingBounds.all { overridingBound -> bounds.indices.any { matches(it, overridingBound) } }
    }

    // the bound of a type parameter declaring none, see boundsMatch
    private val noBounds: List<MemberType> = listOf(ClassType("kotlin/Any", nullable = true))

    // by the located name, as a relocated class might be found next to the original one of the same metadata name,
    // with other supertypes and outer classes, see Owner
    private fun overridables(owner: Owner): Overridables =
        overridablesCache.getOrPutUnlessTransient(
            OwnerKey(owner.name, isBuiltin = builtinClasses()[owner.kmClass.name] === owner.kmClass)
        ) {
            collectOverridables(owner)
        }

    /**
     * Walks the whole supertype hierarchy of the [owner] once,
     * collecting the overridable members with the type arguments substituted,
     * and walks it again, if the JVM methods of the [owner] tell its relocated dependencies, see [relocation],
     * which they are read for only when the walk suggests them: when a supertype is not found,
     * or when a Java member of the name of a member of the [owner] takes a class which might be relocated,
     * like the original one of a relocated Java supertype of an indirect supertype, see [mightBeRelocated],
     * or when a Kotlin supertype walked refers to its own supertypes by relocated names,
     * see [CollectedOverridables.supertypeDependencies], which are then relocated dependencies of the [owner] too,
     * also next to the ones its own class file tells, like of another library, relocated elsewhere.
     */
    private fun collectOverridables(owner: Owner): Overridables {
        val reader = OwnerClassFileReader(owner)
        val ownerRelocation = relocation(owner, reader)
        val collected = collectOverridables(owner, ownerRelocation)
        // the ones the relocation of the owner already tells call for nothing more
        val supertypeDependencies = collected.supertypeDependencies.filter { (metadataName, jvmName) ->
            ownerRelocation.relocation?.located(metadataName)?.let { internalNameOf(it) } != jvmName
        }
        if (ownerRelocation.hasDependencies && supertypeDependencies.isEmpty()) return collected.comparingOwnerJvmMethods(owner)
        val mightBeRelocated = collected.mightBeRelocated(owner)
        if (supertypeDependencies.isEmpty() && !mightBeRelocated) return collected.overridables
        // the JVM methods of a class telling relocated dependencies are compared already, only the ones
        // of the Kotlin supertypes reached, like of another library, relocated elsewhere, are yet to be told
        val signatureRelocation = relocation(
            owner, reader, scanSignatures = !ownerRelocation.hasDependencies, collected.supertypeClasses, collected.isRelocatableMissing,
            supertypeDependencies
        )
        if (signatureRelocation.hasDependencies) return collectOverridables(owner, signatureRelocation).comparingOwnerJvmMethods(owner)
        // the class file, read in vain, is still the one of the JVM methods of the owner, not read again
        val classFile = signatureRelocation.classFile ?: return collected.overridables
        return collected.overridables.withOwnerJvmMethods(
            ownerJvmMethods(owner, collected.overridables.relocation, classFile), comparesOwnerJvmMethods = mightBeRelocated
        )
    }

    /**
     * The [overridables] collected with a relocation, telling whether a supertype [isMissing], see [collectOverridables],
     * and whether one which might be relocated, see [isRelocatable], [isRelocatableMissing],
     * and the Kotlin [supertypeClasses] reached, by the names they are found by, see [relocatedSupertypeNames].
     *
     * @param supertypeDependencies the JVM internal names the Kotlin supertypes reached, which can be loaded,
     *   refer to their own relocated supertypes by, by the names their metadata refers to them by, see [reflectedRelocatedSupertypes].
     */
    private class CollectedOverridables(
        val overridables: Overridables,
        val isMissing: Boolean,
        val isRelocatableMissing: Boolean,
        val supertypeClasses: List<Pair<String, KmClass>>,
        val supertypeDependencies: Map<String, String>
    )

    /**
     * The [CollectedOverridables.overridables] collected with the relocated dependencies of the [owner], as its class file tells,
     * its JVM methods compared with the JVM signatures of its metadata then, see [Overridables.comparesOwnerJvmMethods],
     * telling whether they would be compared without the relocation too, see [mightBeRelocated].
     */
    private fun CollectedOverridables.comparingOwnerJvmMethods(owner: Owner): Overridables =
        overridables.comparingOwnerJvmMethods(unrelocated = mightBeRelocated(owner))

    /**
     * Whether the classes the [owner] refers to might be relocated, as its relocation does not tell, see [collectOverridables]:
     * a supertype is not found, or a function of the [owner] overrides none of the Java members of its name
     * taking a class which might be relocated, like its overload,
     * so that its JVM method would otherwise be the evidence of a shrunk override, see [isShrunk],
     * which the class file is read for anyway, unless it overrides a Kotlin member,
     * or a Java member of the name of a property getter of the [owner] does.
     */
    private fun CollectedOverridables.mightBeRelocated(owner: Owner): Boolean {
        if (isMissing) return true
        fun Overridable.takesRelocatable() = isJava && parameters.any { erasure(it)?.trimStart('[')?.isRelocatable == true }
        return owner.kmClass.functions.any { function ->
            val candidates = overridables.functions[function.name].orEmpty().filter { it.takesRelocatable() }
            candidates.isNotEmpty() && with(overridables) {
                val signature = signature(function)
                candidates.none { it.matches(signature) }
            }
        } || owner.kmClass.properties.any { property ->
            property.getterSignature?.name?.let { getter -> overridables.functions[getter] }.orEmpty().any { it.takesRelocatable() }
        }
    }

    /**
     * Walks the whole supertype hierarchy of the [owner] once, with the classes looked up by the [ownerRelocation],
     * its class file telling the JVM methods of the [owner], unless read only when needed,
     * and again, with the copies of the Kotlin classes Java supertypes name walked apart, if any, see [apartCopies].
     */
    private fun collectOverridables(owner: Owner, ownerRelocation: OwnerRelocation): CollectedOverridables {
        val walk = walkOverridables(owner, ownerRelocation, apartCopies = emptySet())
        val apartCopies = apartCopies(walk)
        if (apartCopies.isEmpty()) return walk.collected
        // unless the walk with the copies apart, reaching other classes, like the original lib/Z, not the copy s3/Z taken for it,
        // tells a name relocated, like lib/old/X of the lib/X the class file of lib/Z names
        val apartWalk = walkOverridables(owner, ownerRelocation, apartCopies)
        return if (apartCopies(apartWalk).containsAll(apartCopies)) apartWalk.collected else walk.collected
    }

    /**
     * The [collected] overridables of a walk of the supertype hierarchy, see [walkOverridables],
     * with the [copies] a Java supertype names by another JVM name than their metadata name, by these names, to their metadata names,
     * but the ones of the metadata names of the direct supertypes of the owner, see javaNamedCopy,
     * and the [relocatedNames] the class files of the Kotlin supertypes walked give the classes, by their metadata names,
     * see [apartCopies].
     */
    private class OverridablesWalk(
        val collected: CollectedOverridables,
        val copies: Map<String, String>,
        val relocatedNames: Map<String, String>
    )

    /**
     * The JVM names of the [OverridablesWalk.copies] which kotlinc links apart from the class of their metadata name,
     * as a class of its own, see javaNamedCopy, like s3/X of lib/X, which a Java interface names, reached also next to
     * the original lib/X through a Kotlin supertype, or alone, its supertypes then looked up by their metadata names:
     * only where the original is found by its metadata name itself, and nothing tells that name relocated,
     * like a class file naming it lib/old/X, or the relocation of the owner, as the copy might be the relocated original then,
     * like in a fat jar shading the whole library, and kotlinc, seeing the classes not relocated, would take it for the original,
     * and so are the supertypes of the copy, which kotlinc looks up by their metadata names,
     * never by the names the class file of the copy gives them, like s3/Y of a copy shipped with its own supertype.
     */
    private fun apartCopies(walk: OverridablesWalk): Set<String> {
        val relocation = walk.collected.overridables.relocation
        return walk.copies.filterTo(HashMap()) { (name, metadataName) ->
            declaration(metadataName).kotlin != null && isFoundByMetadataName(metadataName, walk.relocatedNames, relocation) &&
                hasSupertypesFoundByMetadataNames(name, walk.relocatedNames, relocation)
        }.keys
    }

    /**
     * Whether the class of the [metadataName] is found by that name itself, as kotlinc finds it, not relocated,
     * as far as the [relocatedNames] the class files of the Kotlin supertypes walked give the classes, and the [relocation] tell,
     * see [apartCopies].
     */
    private fun isFoundByMetadataName(metadataName: String, relocatedNames: Map<String, String>, relocation: Relocation?): Boolean {
        if (!metadataName.isRelocatable) return true
        val declaration = declaration(metadataName)
        return declaration.isFound && declaration.kotlin.let { it == null || it.name == metadataName } &&
            relocatedNames[metadataName].let { it == null || it == metadataName } &&
            located(relocation, metadataName).let { it == null || it == metadataName || !declaration(it).isFound }
    }

    /**
     * Whether the supertypes of the copy of the [name] are found by their metadata names, see [isFoundByMetadataName].
     */
    private fun hasSupertypesFoundByMetadataNames(name: String, relocatedNames: Map<String, String>, relocation: Relocation?): Boolean =
        declaration(name).kotlin?.supertypes.orEmpty().all { type ->
            (type.classifier as? KmClassifier.Class)?.name?.let { isFoundByMetadataName(it, relocatedNames, relocation) } ?: true
        }

    /**
     * Walks the whole supertype hierarchy of the [owner] once, see [collectOverridables],
     * with the copies of the [apartCopies], by the JVM names Java supertypes name them by, walked apart from the class
     * of their metadata name, see [OverridablesWalk.copies].
     */
    private fun walkOverridables(owner: Owner, ownerRelocation: OwnerRelocation, apartCopies: Set<String>): OverridablesWalk {
        val ownerClass = owner.kmClass
        // the Java types, named by their JVM names, might be relocated, unlike the types of the Kotlin metadata,
        // so they are looked up, and matched, also by the names the metadata would refer to them by, see unlocated
        val relocation = ownerRelocation.relocation
        var isMissing = false
        var isRelocatableMissing = false
        // see Overridables.anyMembersOverridden
        val anyMembersOverridden = HashSet<String>()
        val supertypeClasses = mutableListOf<Pair<String, KmClass>>()
        val ownerSubstitution = ownerSubstitution(owner, relocation)
        // the JVM package, telling which package-private Java methods are visible, of the located name,
        // without the leading '.' of a local class
        val ownerPackage = owner.name.removePrefix(".").substringBeforeLast('/', "").replace('/', '.')
        val functions = mutableMapOf<String, MutableList<Overridable>>()
        val properties = mutableMapOf<String, MutableList<Overridable>>()
        // the methods of Object, as Any, a supertype of every class, has no Java class, see findDeclaration
        val hiddenPlatformFunctions = objectMethods.mapValuesTo(mutableMapOf()) { (_, methods) -> methods.toMutableList() }
        // the type arguments a Java class gives are platform types, like the Integer of GenericPut<Integer>, see javaSupertypes,
        // which kotlin-reflect describes as not nullable, so that a Kotlin member given them takes no primitive type, see primitivesMatch
        val isJavaOwner = declaration(owner.name).let { it.kotlin == null && it.java != null }
        val pending = ArrayDeque(ownerClass.supertypes.mapNotNull { supertype ->
            val type = kotlinType(supertype, ownerSubstitution) as? ClassType
            if (type == null || !isJavaOwner || ownerClass.name in PURE_IMPLEMENTATIONS) type
            else type.copy(arguments = type.arguments.map { TypeArgument(it.variance, it.type.flexible()) })
        })
        // every class and interface is a subtype of Any, also when it is reached only through Java interfaces
        pending += ClassType("kotlin/Any")
        // a class is never its own supertype, which matters for Any itself
        val visited = mutableSetOf(ownerClass.name)
        val kotlinSupertypes = HashMap<String, List<String>>()
        // the relocation of each Kotlin class found by another name than the one of its metadata, by the names of its supertypes,
        // which are relocated with it, see Owner.relocation, like the Kotlin interface p/lib/Listener of p/lib/Base,
        // the superclass a relocated Java class names shaded/p/lib/Base, which tells no relocation itself, see relocation
        val supertypeRelocations = HashMap<String, Relocation>()
        // the names the supertypes of each Kotlin class reached are found by, as its JVM class refers to them, by their metadata names,
        // like app/shaded/lib/Listener of the lib/Listener implemented by app/Mid, looked up first, as an original lib/Listener
        // next to the relocated one might be of another version
        val reflectedSupertypeNames = HashMap<String, String>()
        val supertypeDependencies = mutableListOf<Pair<String, String>>()
        val locatedSupertypes = HashMap<String, String>()
        // a supertype of a Java class, named by its JVM name, named by the name the metadata of the Kotlin class found there tells,
        // like unlocatedName names it, found then by its JVM name, so that the members inherited from it are, see locatedName,
        // or else as the metadata would, see unlocated
        // which is then the class the JVM links, also when it names itself so, like s1/sub/Listener.Callback,
        // or when the relocation of the owner tells another name of its metadata name, like shaded/lib/sub/Listener.Callback,
        // as the Java class names it by the name it is found by, see javaNamedSupertypes,
        // but for a direct supertype of the owner, whose class file tells the name it is found by, also when reached later,
        // like lib/sub/Listener named s2/Listener next to a Java supertype naming another copy of it, s3/Listener
        val javaNamedSupertypes = HashSet<String>()
        val ownerSupertypeNames = ownerClass.supertypes.mapNotNullTo(HashSet()) { (it.classifier as? KmClassifier.Class)?.name }
        // the JVM names of the classes a Java supertype names, of the metadata name of a direct supertype of the owner,
        // by the supertypes reached through it, like the original lib/X, or s3/X, a copy of it relocated alone,
        // which the JVM links, as kotlinc does, also next to the direct supertype found by another name,
        // like lib/X relocated to lib/old/X, a copy then reached apart, see javaNamedCopy
        val javaNamedCopies = IdentityHashMap<ClassType, String>()
        // the names the classes of the supertypes visited are found by
        val foundNames = HashSet<String>()
        // the copies a Java supertype names, of other metadata names than the ones of the direct supertypes of the owner,
        // by their JVM names, see OverridablesWalk.copies, and the types of the ones walked apart, see apartCopies
        val copies = HashMap<String, String>()
        val apartCopyTypes = IdentityHashMap<ClassType, String>()
        // the names the class files of the Kotlin supertypes walked give the classes, by their metadata names, see apartCopies
        val relocatedNames = HashMap<String, String>()
        // the names the copies walked apart are found by, see Overridables.apartCopies
        val apartFoundNames = HashSet<String>()
        // the metadata names of the direct supertypes of the owner whose reflected names only a Java class naming a copy of them tells,
        // like s3/X of lib/X, see Overridables.missingSupertype
        val copyReflected = HashSet<String>()
        // the metadata names of the supertypes of a copy a Java class names, like lib/Y of s3/X, which kotlinc looks up by these names,
        // by the name the copy is found by, and the name its class file gives them, if another, like sh/lib/Y, relocated,
        // or s3/Y, copied with it, and so maybe the class kotlinc finds, as a library shaded whole looks alike, or maybe missing
        val copyPushed = HashMap<String, Pair<String, String?>>()
        // the metadata names of the supertypes reached through the ones copied with a copy, see copyPushed,
        // which the walk follows by the class files of the copies, so that whether kotlinc finds them is not told
        val copyReached = HashSet<String>()
        // the metadata names the owner, and the Kotlin classes walked which are not reached through a copy, name their supertypes by,
        // which kotlinc looks them up by, like the lib/X of `KL : lib.X`
        val metadataNames = ownerSupertypeNames.toHashSet()
        // and the names Java classes give missing classes, like lib/X of `JB extends lib.X`, translated back like the metadata names
        val missingJavaNamed = HashSet<String>()
        // the metadata names of the classes kotlinc cannot find, as walked, and of the ones found only as a copy, like s3/X of lib/X,
        // which kotlinc cannot find when named so by the metadata, see metadataNames, unless a class file tells them relocated
        val missingNames = ArrayList<Pair<String, Boolean>>()
        fun metadataNamedSupertype(supertype: ClassType): ClassType {
            val unlocated = supertype.unlocated(relocation)
            val metadataName = kotlinNameOf(supertype.name) ?: return unlocated.also {
                // a missing class a Java class names, which kotlinc looks up by that name, see metadataNames
                if (!declaration(supertype.name).isFound) missingJavaNamed += it.name
            }
            if (metadataName in ownerSupertypeNames) {
                // not translated back, like lib/X of a Java supertype, the name of lib/sub/X relocated to lib/, next to lib/ to lib/old/,
                // as the class found there tells its own name
                if (metadataName != supertype.name && reflectedSupertypeNames.putIfAbsent(metadataName, supertype.name) == null) {
                    copyReflected += metadataName
                }
                return unlocated.copy(name = metadataName).also { javaNamedCopies[it] = supertype.name }
            }
            if (metadataName != supertype.name) copies.putIfAbsent(supertype.name, metadataName)
            // nor named so, as the class of the metadata name, found by that name itself, is walked apart from it
            if (supertype.name in apartCopies) return unlocated.copy(name = metadataName).also { apartCopyTypes[it] = supertype.name }
            if (reflectedSupertypeNames.putIfAbsent(metadataName, supertype.name) == null) {
                javaNamedSupertypes += metadataName
            }
            return unlocated.copy(name = metadataName)
        }

        while (pending.isNotEmpty()) {
            val supertype = pending.removeFirst()
            // a copy walked apart, before or after the class of its metadata name, once
            val apartCopy = apartCopyTypes[supertype]
            if (apartCopy != null && apartCopy in foundNames) continue
            val isFirstVisit = apartCopy == null && visited.add(supertype.name)
            // the lib/X or s3/X a Java supertype names, after the direct lib/X of the owner, visited first, found by another name
            val javaNamedCopy = if (isFirstVisit) null else apartCopy ?: javaNamedCopies[supertype]?.takeIf { it !in foundNames }
            if (!isFirstVisit && javaNamedCopy == null) continue

            // the function types have no declarations to read
            parseFunctionTypeName(supertype.name)?.let { functionTypeName ->
                functions.getOrPut("invoke") { mutableListOf() } += Overridable(
                    receiver = null,
                    parameters = supertype.arguments.dropLast(1).map { it.type },
                    typeParameterCount = 0,
                    isJava = false
                )
                if (functionTypeName.kind.isReference) {
                    // the members of KFunction
                    pending += ClassType("kotlin/reflect/KFunction", listOfNotNull(supertype.arguments.lastOrNull()))
                }
                continue
            }

            val reflectedName = reflectedSupertypeNames[supertype.name]
            // unless the class file of the owner itself tells the name it is found by, or that it is not relocated
            // like lib/sub/Listener of app/Owner, which the class file names so, next to a Java supertype naming another copy, s3/Listener
            val isOwnerNamed = relocation?.tells(supertype.name) ?: (supertype.name in ownerRelocation.metadataNamedSupertypes)
            val told = if (reflectedName == null || supertype.name in javaNamedSupertypes || !isOwnerNamed) null else {
                foundDeclaration(relocation, supertype.name).takeIf { (name, declaration) ->
                    declaration.isFound && (name != supertype.name || located(relocation, supertype.name) == null)
                }
            }
            val reflected = if (javaNamedCopy != null) javaNamedCopy to declaration(javaNamedCopy)
                else told ?: reflectedName?.let { it to declaration(it) }?.takeIf { it.second.isFound }
            val (foundName, declaration) = reflected ?: foundDeclaration(relocation, supertype.name).let { found ->
                val supertypeRelocation = supertypeRelocations[supertype.name]?.takeIf { !found.second.isFound } ?: return@let found
                foundDeclaration(supertypeRelocation, supertype.name).takeIf { it.second.isFound } ?: found
            }
            foundNames += foundName
            if (javaNamedCopy != null && declaration.kotlin.let { it != null && it.name != foundName }) apartFoundNames += foundName
            if (declaration.isFound && foundName != supertype.name && javaNamedCopy == null) locatedSupertypes[supertype.name] = foundName
            if (!declaration.isFound) {
                isMissing = true
                if (supertype.name.isRelocatable) isRelocatableMissing = true
            }
            // not found, or a nested class whose outer class is missing, like lib/Holder.N, which kotlinc finds through its outer class,
            // or found only by the name a copy tells, which kotlinc does not look the class up by, see Overridables.missingSupertype
            val isCopy = javaNamedCopy != null || foundName in copies
            val pushedBy = copyPushed[supertype.name]
            // also when found in the package of the copy by another name, like s3/X of the lib/X of s3/Z, which the class file of a copy
            // which cannot be loaded tells, while not reflected
            val isCopyReached = supertype.name in copyReached || pushedBy != null && (
                pushedBy.second.let { it != null && packageOf(it) == packageOf(pushedBy.first) } ||
                    (foundName != supertype.name && packageOf(foundName) == packageOf(pushedBy.first))
                )
            // but a built-in type, or a JDK class, which kotlinc always finds, also where this classpath tells no declaration of it
            if (!isCopy && !isCopyReached && supertype.name.isRelocatable && (
                    (!declaration.isFound && pushedBy?.second?.let { declaration(it).isFound } != true) ||
                    (told == null && reflected != null && supertype.name in copyReflected && !foundDeclaration(relocation, supertype.name).second.isFound) ||
                    (declaration.kotlin != null && '.' in supertype.name.substringAfterLast('/') && !isOuterFound(supertype.name, foundName, relocation)))
            ) {
                missingNames += supertype.name to false
            } else if (javaNamedCopy == null && !isCopyReached && declaration.isFound && foundName in copies &&
                !foundDeclaration(relocation, supertype.name).second.isFound
            ) {
                missingNames += supertype.name to true
            }
            val pendingCount = pending.size
            if (declaration.isFound && (declaration.kotlin?.supertypes?.size ?: 2) > 1) anyMembersOverridden += ANY_MEMBERS_CALLABLE
            declaration.kotlin?.takeIf { it.name != "kotlin/Any" }?.functions?.forEach { function ->
                if (function.name in ANY_MEMBERS_CALLABLE && function.valueParameters.isEmpty()) anyMembersOverridden += function.name
            }

            declaration.kotlin?.let { kmClass ->
                // the dependencies of a copy, like of s3/X, tell nothing of the relocation of the owner
                if (foundName.isRelocatable && javaNamedCopy == null) {
                    supertypeClasses += foundName to kmClass
                    reflectedRelocatedSupertypes(foundName, kmClass).forEach { (metadataName, jvmName) ->
                        supertypeDependencies += internalNameOf(metadataName) to jvmName
                        val reflected = inPackage(packageOf(jvmName), metadataName.substringAfterLast('/'))
                        reflectedSupertypeNames.putIfAbsent(metadataName, reflected)
                        // but the class file of a copy a Java supertype names, taken for the class of its metadata name,
                        // like s3/Z, naming s3/X, which it was copied with, tells nothing of the relocation of the classes
                        if (foundName !in copies) relocatedNames.putIfAbsent(metadataName, reflected)
                    }
                }
                // of both copies of a Java-named one, see javaNamedCopy
                kotlinSupertypes[kmClass.name] = kmClass.supertypes.mapNotNull { (it.classifier as? KmClassifier.Class)?.name }.let { names ->
                    if (javaNamedCopy != null) (kotlinSupertypes[kmClass.name].orEmpty() + names).distinct() else names
                }
                // nor is a copy where the class of its metadata name is found, nor does it tell how its supertypes are relocated
                if (foundName != kmClass.name && javaNamedCopy == null) {
                    locatedSupertypes.putIfAbsent(kmClass.name, foundName)
                    Relocation.of(kmClass.name, foundName)?.let { supertypeRelocation ->
                        kotlinSupertypes.getValue(kmClass.name).forEach {
                            supertypeRelocations.putIfAbsent(it, supertypeRelocation)
                        }
                    }
                }
                val substitution = supertypeSubstitution(relocation, kmClass, supertype)
                val isSameModuleName = kmClass.moduleName == ownerClass.moduleName
                // the JVM name of an internal member is mangled with the module name, sanitized like by the compiler,
                // unless it is a @PublishedApi one; the module name is absent only from the built-in declarations,
                // read from .kotlin_builtins, which have no internal members
                val mangledSuffix by lazy { kmClass.moduleName?.let { "$" + it.replace(nonIdentifierCharacters, "_") } }
                fun visibility(visibility: Visibility, signature: JvmMethodSignature?): MemberVisibility {
                    if (visibility != Visibility.INTERNAL) return MemberVisibility.Visible
                    val suffix = mangledSuffix
                    return when {
                        signature != null && suffix != null && signature.name.endsWith(suffix) ->
                            MemberVisibility.Mangled(signature.toString(), isSameModuleName)
                        else -> MemberVisibility.Unmangled(isSameModuleName)
                    }
                }
                kmClass.functions.filter { it.visibility.isOverridable }.forEach { function ->
                    val memberVisibility = visibility(function.visibility, function.signature)
                    val typeParameters = memberTypeParameters(function.typeParameters, substitution)
                    val parameters = function.valueParameters.map { kotlinType(it.type, substitution, typeParameters) }
                    functions.getOrPut(function.name) { mutableListOf() } += Overridable(
                        contexts = function.contextParameters.map {
                            kotlinType(it.type, substitution, typeParameters)
                        },
                        receiver = function.receiverParameterType?.let {
                            kotlinType(it, substitution, typeParameters)
                        },
                        parameters = parameters,
                        typeParameterCount = function.typeParameters.size,
                        isJava = false,
                        visibility = memberVisibility,
                        declaresDefaultValues = function.valueParameters.indices.filter {
                            function.valueParameters[it].declaresDefaultValue
                        }.toSet(),
                        key = memberKey(kmClass, function),
                        primitives = substitutedJvmPrimitives(function, parameters),
                        typeParameterBounds = function.typeParameters.map { typeParameter ->
                            typeParameter.upperBounds.map { kotlinType(it, substitution, typeParameters) }
                        }
                    )
                }
                kmClass.properties.filter { it.visibility.isOverridable }.forEach { property ->
                    val memberVisibility = visibility(property.visibility, property.getterSignature)
                    val typeParameters = memberTypeParameters(property.typeParameters, substitution)
                    properties.getOrPut(property.name) { mutableListOf() } += Overridable(
                        contexts = property.contextParameters.map {
                            kotlinType(it.type, substitution, typeParameters)
                        },
                        receiver = property.receiverParameterType?.let {
                            kotlinType(it, substitution, typeParameters)
                        },
                        parameters = emptyList(),
                        typeParameterCount = property.typeParameters.size,
                        isJava = false,
                        visibility = memberVisibility,
                        key = memberKey(kmClass, property)
                    )
                }
                kmClass.supertypes.forEach { type ->
                    (kotlinType(type, substitution) as? ClassType)?.let { pending += it }
                }
            }

            declaration.java?.let { javaClass ->
                val substitution = javaSubstitution(javaClass, supertype)
                javaMethods(javaClass, ownerPackage, substitution).forEach { (name, method) ->
                    if (name !in declaration.hiddenJavaMethods) {
                        functions.getOrPut(name) { mutableListOf() } += method.withUnlocated(relocation)
                    } else if (method.isPlatform) {
                        hiddenPlatformFunctions.getOrPut(name) { mutableListOf() } += method
                    }
                }
                // the supertypes of a built-in type are known from its Kotlin declaration
                if (declaration.kotlin == null) {
                    javaSupertypes(javaClass, substitution).forEach { pending += metadataNamedSupertype(it) }
                }
            }

            declaration.javaClassFile?.let { classFile ->
                val signature = classFile.signature?.let { genericClassSignature(it) }
                val substitution = classFileSubstitution(signature, supertype)
                asmMethods(classFile.methods, classFile.packageName, ownerPackage, substitution).forEach { (name, method) ->
                    functions.getOrPut(name) { mutableListOf() } += method.withUnlocated(relocation)
                }
                classFileSupertypes(classFile, signature, substitution).forEach { pending += metadataNamedSupertype(it) }
            }
            val pushed = (pendingCount until pending.size).map { pending[it].name }
            val kmClass = declaration.kotlin
            if (isCopyReached) {
                copyReached += pushed
            } else if (isCopy && kmClass != null) {
                val copyNames = if (!foundName.isRelocatable) emptyMap() else reflectedRelocatedSupertypes(foundName, kmClass)
                    .map { (metadataName, jvmName) -> metadataName to inPackage(packageOf(jvmName), metadataName.substringAfterLast('/')) }
                    .toMap()
                pushed.forEach { copyPushed.putIfAbsent(it, foundName to copyNames[it]) }
            } else if (kmClass != null) {
                metadataNames += pushed
            }
        }

        // only the name and the relocation are captured, as the overridables are cached
        val ownerName = owner.name
        val overridables = Overridables(
            relocation, ownerSubstitution, functions, properties, hiddenPlatformFunctions,
            ownerJvmMethods(owner, relocation, ownerRelocation.classFile), kotlinSupertypes, locatedSupertypes,
            // the copies of the direct supertypes of the owner too, see javaNamedCopy, but where kotlinc would not find their supertypes
            apartFoundNames.filterTo(HashSet()) { it in apartCopies || hasSupertypesFoundByMetadataNames(it, relocatedNames, relocation) },
            missingNames.firstOrNull { (name, isCopy) ->
                !isCopy || name in missingJavaNamed ||
                    name in metadataNames && relocatedNames[name].let { it == null || !declaration(it).isFound }
            }?.first,
            anyMembersOverridden
        ) { jvmMethod ->
            val failureCount = transientFailures.count()
            // the descriptors of the metadata are not relocated, unlike the ones of a relocated class
            val declares = if (relocation == null) declaresResolvedJvmMethod(ownerName, jvmMethod) else null
            TransientFailures.Outcome(declares, isFinal = transientFailures.count() == failureCount)
        }
        return OverridablesWalk(
            CollectedOverridables(overridables, isMissing, isRelocatableMissing, supertypeClasses, supertypeDependencies.uniquePairs()),
            copies, relocatedNames
        )
    }

    /**
     * Whether the outer class of the nested class of the [metadataName], found by the [foundName], is found,
     * by the [relocation], or by the name it is found by, like the one a Java class names, relocated with the outer class,
     * see [Overridables.missingSupertype].
     */
    private fun isOuterFound(metadataName: String, foundName: String, relocation: Relocation?): Boolean {
        if (foundDeclaration(relocation, metadataName.substringBeforeLast('.')).second.isFound) return true
        val outerEnd = maxOf(foundName.lastIndexOf('.'), foundName.lastIndexOf('$'))
        return outerEnd > foundName.lastIndexOf('/') && declaration(foundName.substring(0, outerEnd)).isFound
    }

    /**
     * The JVM internal names the JVM class of the Kotlin class [kmClass], found by the [name], refers to its relocated supertypes by,
     * see [relocatedNames], by the names its metadata refers to them by, like `app/shaded/lib/Listener` of `lib/Listener`,
     * or none, if the class cannot be loaded: only reflected, as the class of a supertype reached is loaded for its metadata anyway,
     * while its class file is read only when the JVM methods of the class whose members are checked call for it,
     * see [relocatedSupertypeNames].
     */
    private fun reflectedRelocatedSupertypes(name: String, kmClass: KmClass): Map<String, String> {
        val metadataSupertypes = kmClass.relocatableSupertypes()
        if (metadataSupertypes.isEmpty()) return emptyMap()
        val jvmSupertypes = reflectedSupertypeNames(name) ?: return emptyMap()
        return relocatedNames(metadataSupertypes.keys, jvmSupertypes).mapKeys { (metadataName, _) -> metadataSupertypes.getValue(metadataName) }
    }

    /**
     * Reads the JVM methods of the [owner], see [Overridables.ownerJvmMethods], from its [classFile], if already read,
     * or else when needed, capturing only its name, whether it might have DefaultImpls, the [relocation], and the [classFile],
     * as the overridables are cached.
     */
    private fun ownerJvmMethods(owner: Owner, relocation: Relocation?, classFile: OwnerClassFile?): FinalOnce<OwnerJvmMethods?> {
        val ownerName = owner.name
        val hasDefaultImpls = owner.kmClass.mayHaveDefaultImpls
        return FinalOnce {
            // a transient failure is marked on this thread by the lookup failing, telling the caller not to cache
            val failureCount = transientFailures.count()
            // the descriptors of a relocated class file, compared with the JVM signatures of its metadata, which are not,
            // also as they are, as a type of a package starting like the relocation prefix might not be relocated
            val ownerClassFile = classFile ?: ownerClassFile(ownerName)
            val jvmMethods = jvmMethods(ownerName, hasDefaultImpls, ownerClassFile)?.let { methods ->
                OwnerJvmMethods(
                    if (relocation == null) methods else methods.flatMapTo(HashSet()) { listOf(it, relocation.unlocatedDescriptor(it)) },
                    located = methods,
                    declared = methods - ownerClassFile.syntheticMethods
                )
            }
            TransientFailures.Outcome(jvmMethods, isFinal = transientFailures.count() == failureCount)
        }
    }

    /**
     * Whether this Kotlin class is an interface which might have a `DefaultImpls` class
     * holding the bodies of its members, absent from the interface itself, as told by its metadata:
     * compiled with `-jvm-default=disable`, without the method bodies in the interface,
     * and declaring a member with a body, which most interfaces do not,
     * so that the `DefaultImpls` class is neither looked up nor loaded in vain,
     * and without depending on the `InnerClasses` attribute, which a shrinker, like R8, might remove.
     * In the compatibility mode, like with the default `-jvm-default=enable`,
     * the `DefaultImpls` class only mirrors the default methods of the interface, the private members staying there.
     * A `DefaultImpls` class of an interface without member bodies, holding only the methods
     * of the default values of its parameters, like `find${'$'}default`, or of the annotations of its properties,
     * like `getName${'$'}annotations`, holds no JVM method of a member, so it does not matter here.
     */
    private val KmClass.mayHaveDefaultImpls: Boolean
        get() = kind == ClassKind.INTERFACE && !hasMethodBodiesInInterface &&
            (functions.any { it.modality != Modality.ABSTRACT } || properties.any { it.modality != Modality.ABSTRACT })

    /**
     * The JVM methods of a Kotlin class, as names followed by descriptors, see [declaredMethods],
     * including the members of an interface relocated to its `DefaultImpls` class, if it [hasDefaultImpls],
     * like with `-jvm-default=disable`, as if they were declared in the interface, unless they are unknown,
     * or `null` if the methods of the class itself can be neither read nor reflected.
     * The class is reflected only when its class file is not served, or neither parsed nor its method table read,
     * which is then the same evidence, as the class is already loaded, being the owner of the resolved members,
     * and so is its `DefaultImpls` class, loaded by its name, unless the class file of the interface is served,
     * when the absence of the class file of `DefaultImpls` tells that there is none.
     *
     * @param classFile the class file of the class, see [ownerClassFile].
     */
    private fun jvmMethods(className: String, hasDefaultImpls: Boolean, classFile: OwnerClassFile): Set<String>? {
        // the package is separated with '/', and nested classes with '.'
        val internalName = className.replace('.', '$')
        val methods = classFile.methods?.toMutableSet() ?: return null
        if (!hasDefaultImpls) return methods
        val defaultImplsName = "$className.DefaultImpls"
        val defaultImplsFile = readClassBytesByMetadataName(defaultImplsName)
        if (defaultImplsFile != null || !classFile.isServed) {
            // the static method of DefaultImpls takes the interface instance as the first parameter
            val instanceParameter = "(L$internalName;"
            // the methods of the interface itself are still known when the ones of DefaultImpls are not
            declaredMethods(defaultImplsName, defaultImplsFile?.let { readClass(it)?.methods })?.forEach { method ->
                if (method.access and Opcodes.ACC_STATIC != 0 && method.descriptor.startsWith(instanceParameter)) {
                    methods += method.name + "(" + method.descriptor.removePrefix(instanceParameter)
                }
            }
        }
        return methods
    }

    /**
     * A method of a class.
     *
     * @param access the access flags, whose `ACC_STATIC` is the [Modifier.STATIC] of a reflected method.
     * @param signature the generic signature, if read from a class file declaring it.
     */
    private class DeclaredMethod(
        val access: Int,
        val name: String,
        val descriptor: String,
        val signature: String? = null
    ) {
        // neither a synthetic method, like lambda${'$'}run${'$'}0 or access${'$'}getValue, nor a bridge, is in the metadata
        val isSynthetic: Boolean get() = access and (Opcodes.ACC_SYNTHETIC or Opcodes.ACC_BRIDGE) != 0

        val isStatic: Boolean get() = access and Opcodes.ACC_STATIC != 0

        // a synthetic method, like other${'$'}default of a default argument, or a private static one named with a ${'$'},
        // like tr${'$'}lambda${'$'}0 of the body of a lambda, or tr${'$'}loc of a local function, which the compiler does not mark synthetic,
        // is the one of no member, nor of a @JvmStatic function of the companion object, unlike a private one of a plain name
        val isCompilerHelper: Boolean get() = isSynthetic || (isStatic && access and Opcodes.ACC_PRIVATE != 0 && '$' in name)
    }

    /**
     * The [methods] declared by the class of the [className], but the static ones of the `@JvmStatic` functions,
     * and property accessors, of its [companionObject], like `js(Lp/lib/Event;I)V` of `@JvmStatic fun js(e: Event, n: Int = 0)`,
     * also of their `@JvmOverloads`, each delegating to the method of the companion object of the same name and descriptor,
     * which is then the JVM method of a member of the companion object, never of the class itself,
     * as a class cannot declare two methods of the same name and descriptor:
     * so that they do not keep a class they name from being told relocated alone, see [relocation],
     * when no other class is, unless the signatures of the companion object do not explain them then,
     * while they are still JVM methods of the class otherwise, like next to a member of their shape, see [isShrunk].
     * The class file of the companion object is read only when the class declares a static method which might be such one.
     */
    private fun withoutCompanionDelegates(
        className: String,
        companionObject: String?,
        methods: List<DeclaredMethod>?
    ): List<DeclaredMethod>? {
        if (companionObject == null || methods == null || methods.none { it.isStatic && !it.isCompilerHelper }) return methods
        val companionName = "$className.$companionObject"
        val companionMethods = declaredMethods(companionName, readClassBytesByMetadataName(companionName)?.let { readClass(it)?.methods })
            ?: return methods
        val delegated = companionMethods.filter { !it.isStatic && !it.isSynthetic }.mapTo(HashSet()) { it.name + it.descriptor }
        return methods.filter { !it.isStatic || it.isCompilerHelper || it.name + it.descriptor !in delegated }
    }

    /**
     * The methods declared by a class, [read] from its class file, see [readClass], whether the class can be loaded or not,
     * or reflected, when there is no class file, like when the class loader does not serve it as a resource,
     * or it can be neither parsed nor its method table read, but the class can be loaded,
     * or `null` if they can be neither read nor reflected.
     */
    private fun declaredMethods(className: String, read: List<DeclaredMethod>?): List<DeclaredMethod>? {
        read?.let { return it }
        val clazz = loadClassByMetadataName(className) ?: return null
        return reflectOrNull {
            clazz.declaredMethods.map { DeclaredMethod(it.modifiers, it.name, AsmType.getMethodDescriptor(it)) }
        }
    }

    /**
     * Whether the class declares the [jvmMethod], as a name followed by a descriptor, like `getState${'$'}core()I`,
     * told by resolving the JVM method alone, like the JVM links a call, through a method handle,
     * also when the methods of the class can be neither read nor reflected,
     * like when its class file is not served, or its method table cannot be read, see [scanClass],
     * and another method refers to a class missing from the classpath,
     * which fails reflecting all the methods of the class at once, see [declaredMethods];
     * the JVM method resolved might be inherited, so it is declared only if the class itself is the declaring one.
     * It is `null` if the method cannot be resolved, like when a type of its descriptor cannot be loaded,
     * the types loaded like any other class, so that a transient failure is marked,
     * or the class is not accessible, like in a package not opened by its JVM module.
     */
    private fun declaresResolvedJvmMethod(className: String, jvmMethod: String): Boolean? {
        val clazz = loadClassByMetadataName(className) ?: return null
        val name = jvmMethod.substringBefore('(')
        val descriptor = AsmType.getMethodType(jvmMethod.removePrefix(name))
        val returnType = jvmClass(descriptor.returnType) ?: return null
        val parameterTypes = descriptor.argumentTypes.map { jvmClass(it) ?: return null }
        return try {
            reflectOrNull {
                val lookup = MethodHandles.privateLookupIn(clazz, MethodHandles.lookup())
                val handle = lookup.findVirtual(clazz, name, MethodType.methodType(returnType, parameterTypes))
                lookup.revealDirect(handle).declaringClass == clazz
            }
        } catch (_: ReflectiveOperationException) {
            // not found, or not accessible
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    /**
     * The JVM class of the [type] of a descriptor, loaded like any other class, see [loadClassByMetadataName],
     * or `null` if it cannot be loaded.
     */
    private fun jvmClass(type: AsmType): Class<*>? = when (type.sort) {
        AsmType.VOID -> Void.TYPE
        AsmType.BOOLEAN -> Boolean::class.javaPrimitiveType
        AsmType.CHAR -> Char::class.javaPrimitiveType
        AsmType.BYTE -> Byte::class.javaPrimitiveType
        AsmType.SHORT -> Short::class.javaPrimitiveType
        AsmType.INT -> Int::class.javaPrimitiveType
        AsmType.FLOAT -> Float::class.javaPrimitiveType
        AsmType.LONG -> Long::class.javaPrimitiveType
        AsmType.DOUBLE -> Double::class.javaPrimitiveType
        AsmType.ARRAY -> jvmClass(type.elementType)?.let { element ->
            (1..type.dimensions).fold(element) { array, _ -> java.lang.reflect.Array.newInstance(array, 0).javaClass }
        }
        // the binary name keeps the '$' of a nested class, like the metadata name of the class would tell it
        else -> loadClassByMetadataName(type.internalName)
    }

    /**
     * The class file of a class whose members are checked, read once for all its uses, see [relocation]:
     * whether it [isServed], and the [methods] the class declares, see [declaredMethods],
     * as names followed by descriptors, or `null` if they can be neither read nor reflected,
     * and which of them are synthetic, or bridges, the [syntheticMethods].
     */
    private class OwnerClassFile(val isServed: Boolean, val methods: Set<String>?, val syntheticMethods: Set<String>)

    private fun ownerClassFile(
        className: String,
        bytes: ByteArray? = readClassBytesByMetadataName(className),
        declared: List<DeclaredMethod>? = declaredMethods(className, bytes?.let { readClass(it)?.methods })
    ): OwnerClassFile = OwnerClassFile(
        isServed = bytes != null,
        methods = declared?.mapTo(HashSet()) { it.name + it.descriptor },
        syntheticMethods = declared.orEmpty().filter { it.isSynthetic }.mapTo(HashSet()) { it.name + it.descriptor }
    )

    /**
     * What a class file tells, see [readClass]: the JVM internal [name] of the class,
     * or `null` if the class file does not tell it, like when it is malformed, its generic [signature], if any,
     * the JVM internal names of the superclass, see [superName], which `java/lang/Object` has none, and of the [interfaces],
     * the declared [methods], and whether the class is annotated with the Kotlin metadata, see [isKotlin],
     * also when its annotations cannot be read, so that it cannot be told.
     *
     * @param malformedSupertypes how many direct supertypes are left out, as the class file does not tell their names.
     * @param hasMalformedSuperclass whether the superclass is one of them.
     * @param classAttributes the generic signature, and whether the class is annotated with the Kotlin metadata,
     *   read from the attributes of the class, which a scanned class file reads only when needed, see [scanClass].
     */
    private class ClassFileContent(
        val name: String?,
        val superName: String?,
        val interfaces: List<String>,
        val methods: List<DeclaredMethod>,
        private val classAttributes: Lazy<Pair<String?, Boolean>>,
        val malformedSupertypes: Int = 0,
        val hasMalformedSuperclass: Boolean = false
    ) {
        val hasMalformedSupertype: Boolean get() = malformedSupertypes > 0
        val signature: String? get() = classAttributes.value.first
        val isKotlin: Boolean get() = classAttributes.value.second
        val supertypes: List<String> get() = listOfNotNull(superName) + interfaces
    }

    /**
     * Reads the name, the direct supertypes and the methods of a class file, with their generic signatures,
     * parsed by ASM, or else scanned, when it cannot be parsed, like when it is too new for ASM, see [scanClass],
     * or when ASM would read a malformed supertype index all the same, see [namesSupertypesByClassEntries],
     * which the scan leaves out, or `null` if it can be neither parsed nor scanned, like when it is malformed.
     * Only the parsing is guarded, so that a failure of the code processing the methods is not mistaken for it.
     */
    private fun readClass(bytes: ByteArray): ClassFileContent? {
        var className: String? = null
        var classSignature: String? = null
        var superclassName: String? = null
        var interfaceNames = emptyList<String>()
        var isKotlin = false
        val methods = mutableListOf<DeclaredMethod>()
        try {
            val reader = ClassReader(bytes)
            if (!reader.namesSupertypesByClassEntries()) return scanClass(bytes)
            reader.accept(object : ClassVisitor(Opcodes.ASM9) {
                override fun visit(
                    version: Int,
                    access: Int,
                    name: String,
                    signature: String?,
                    superName: String?,
                    interfaces: Array<out String>?
                ) {
                    className = name
                    classSignature = signature
                    superclassName = superName
                    interfaceNames = interfaces?.toList().orEmpty()
                }

                override fun visitAnnotation(descriptor: String, visible: Boolean): AnnotationVisitor? {
                    if (descriptor == DefaultKotlinIntrospector.METADATA_DESCRIPTOR) isKotlin = true
                    return null
                }

                override fun visitMethod(
                    access: Int,
                    name: String,
                    descriptor: String,
                    signature: String?,
                    exceptions: Array<out String>?
                ): MethodVisitor? {
                    methods += DeclaredMethod(access, name, descriptor, signature)
                    return null
                }
            }, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
        } catch (_: Exception) {
            return scanClass(bytes)
        }
        return ClassFileContent(className, superclassName, interfaceNames, methods, lazyOf(classSignature to isKotlin))
    }

    /**
     * The name, the direct supertypes and the methods of a class file which cannot be parsed, like when it is too new for ASM,
     * or whose supertype index ASM would read all the same, see [readClass],
     * read from the class names of its constant pool, and from its method table,
     * by the access flags, names, descriptors, and generic signatures of the methods,
     * the `Synthetic` attribute read into the access flags, like ASM does, as a class file before Java 5 tells it so,
     * and from the attributes of the class, its generic signature, and its annotations, see [hasMetadataAnnotation],
     * read only when needed, like for a Java class which cannot be loaded, see [readJavaClassFile],
     * which, like the constant pool they refer to, keep their format across the class file versions,
     * so that the methods are known without loading the types of their descriptors, unlike when reflected,
     * or `null` if they cannot be read either, like when the constant pool has an entry of an unknown kind,
     * whose size is unknown then, or the class file is malformed.
     * A malformed index of the class itself, or of a supertype, which is out of the constant pool,
     * or not of a `Class` entry named by a `Utf8` one, or the superclass index 0 of a class other than `java/lang/Object`,
     * see [namesSupertypesByClassEntries], only leaves that name out, the methods being read all the same,
     * as they are when the attributes of the class, following them, cannot be read,
     * the class then of no generic signature, and deemed annotated with the Kotlin metadata, as it cannot be told.
     */
    private fun scanClass(bytes: ByteArray): ClassFileContent? = try {
        val input = ClassFileInput(bytes)
        if (input.readInt() != 0xCAFEBABE.toInt()) return null
        // the minor and the major version
        input.skipNBytes(4)
        val constantCount = input.readUnsignedShort()
        val utf8 = arrayOfNulls<String>(constantCount)
        // the index of the name of each Class entry
        val classNameIndexes = IntArray(constantCount)
        var index = 1
        while (index < constantCount) {
            when (input.readUnsignedByte()) {
                // Utf8
                1 -> utf8[index] = input.readUTF()
                // Class
                7 -> classNameIndexes[index] = input.readUnsignedShort()
                // String, MethodType, Module, Package
                8, 16, 19, 20 -> input.skipNBytes(2)
                // MethodHandle
                15 -> input.skipNBytes(3)
                // Integer, Float, Fieldref, Methodref, InterfaceMethodref, NameAndType, Dynamic, InvokeDynamic
                3, 4, 9, 10, 11, 12, 17, 18 -> input.skipNBytes(4)
                // Long and Double, taking two entries
                5, 6 -> {
                    input.skipNBytes(8)
                    index++
                }
                else -> return null
            }
            index++
        }
        // the name of the Class entry of the index, the entry 0 of no name, as is any entry of another kind,
        // or an index out of the constant pool
        fun className(index: Int): String? = classNameIndexes.getOrNull(index)?.let { utf8.getOrNull(it) }
        val classAccess = input.readUnsignedShort()
        val name = className(input.readUnsignedShort())
        // the superclass, of the entry 0 only for java/lang/Object, which has none, like a module descriptor
        val superclass = input.readUnsignedShort()
        val superName = className(superclass)
        val hasNoSuperclass = superclass == 0 && (name == OBJECT_INTERNAL_NAME || isModuleDescriptor(classAccess, name))
        val hasMalformedSuperclass = superName == null && !hasNoSuperclass
        val interfaces = List(input.readUnsignedShort()) { className(input.readUnsignedShort()) }
        // the fields, by their access flags, names and descriptors, followed by their attributes
        repeat(input.readUnsignedShort()) {
            input.skipNBytes(6)
            scanAttributes(input, utf8)
        }
        val methods = List(input.readUnsignedShort()) {
            val access = input.readUnsignedShort()
            val methodName = utf8[input.readUnsignedShort()] ?: return null
            val descriptor = utf8[input.readUnsignedShort()] ?: return null
            val (isSynthetic, signature) = scanAttributes(input, utf8)
            DeclaredMethod(access or (if (isSynthetic) Opcodes.ACC_SYNTHETIC else 0), methodName, descriptor, signature)
        }
        // the attributes of the class, following all the rest, read only when needed, and guarded on their own,
        // so that the supertypes and the methods are known also when they cannot be read,
        // the class then of no generic signature, and maybe a Kotlin one
        val classAttributesOffset = input.offset
        val classAttributes = lazy {
            try {
                scanAttributes(ClassFileInput(bytes, classAttributesOffset), utf8, ofClass = true)
                    .let { (_, signature, isKotlin) -> signature to isKotlin }
            } catch (_: IOException) {
                null to true
            } catch (_: IndexOutOfBoundsException) {
                null to true
            }
        }
        ClassFileContent(
            name, superName, interfaces.filterNotNull(), methods, classAttributes,
            malformedSupertypes = (if (hasMalformedSuperclass) 1 else 0) + interfaces.count { it == null },
            hasMalformedSuperclass = hasMalformedSuperclass
        )
    } catch (_: IOException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    /**
     * The input of the class file [bytes], scanned from the [offset], see [scanClass],
     * telling the [offset] it has got to, so that a part of the class file is read in place, or later.
     */
    private class ClassFileInput private constructor(
        val bytes: ByteArray,
        private val stream: PositionedInputStream
    ) : DataInputStream(stream) {

        constructor(bytes: ByteArray, offset: Int = 0) : this(bytes, PositionedInputStream(bytes, offset))

        val offset: Int get() = stream.position

    }

    private class PositionedInputStream(bytes: ByteArray, offset: Int) : ByteArrayInputStream(bytes, offset, bytes.size - offset) {
        val position: Int get() = pos
    }

    /**
     * Scans the attributes of a field, of a method, or [ofClass], from the [input] of the class file,
     * see [scanClass], each skipped by its length, but the `Signature` one, and the annotations of the class,
     * telling whether the `Synthetic` one is there, the generic signature, if any,
     * and whether an annotation is the Kotlin metadata, or might be, see [hasMetadataAnnotation].
     *
     * @param utf8 the `Utf8` entries of the constant pool, by their indexes.
     */
    private fun scanAttributes(
        input: ClassFileInput,
        utf8: Array<String?>,
        ofClass: Boolean = false
    ): Triple<Boolean, String?, Boolean> {
        var isSynthetic = false
        var signature: String? = null
        var isKotlin = false
        repeat(input.readUnsignedShort()) {
            val attribute = utf8[input.readUnsignedShort()]
            val length = input.readInt().toUInt().toLong()
            if (attribute == "Signature" && length == 2L) {
                signature = utf8[input.readUnsignedShort()]
            } else if (ofClass && (attribute == "RuntimeVisibleAnnotations" || attribute == "RuntimeInvisibleAnnotations")) {
                // read in place
                if (length > input.available()) throw EOFException()
                if (hasMetadataAnnotation(input.bytes, input.offset, length.toInt(), utf8)) isKotlin = true
                input.skipNBytes(length)
            } else {
                if (attribute == "Synthetic") isSynthetic = true
                input.skipNBytes(length)
            }
        }
        return Triple(isSynthetic, signature, isKotlin)
    }

    /**
     * Whether an annotation of the annotations of the [length] at the [offset] of the class file [bytes],
     * the content of a `RuntimeVisibleAnnotations`, or a `RuntimeInvisibleAnnotations`, attribute
     * of a class file which cannot be parsed, see [scanClass],
     * is the Kotlin metadata, told by the types of the annotations, their elements skipped,
     * or might be, when the annotations cannot be read, like when an element is of an unknown kind, whose size is unknown then.
     *
     * @param utf8 the `Utf8` entries of the constant pool, by their indexes.
     */
    private fun hasMetadataAnnotation(bytes: ByteArray, offset: Int, length: Int, utf8: Array<String?>): Boolean = try {
        val input = DataInputStream(ByteArrayInputStream(bytes, offset, length))
        // the nesting is bounded, as the elements of a malformed attribute might nest without an end
        fun skipElement(depth: Int) {
            if (depth > 16) throw IOException("annotation elements nested too deep")
            when (input.readUnsignedByte().toChar()) {
                // a constant, of a primitive type or a String, and a class, by the index of its value
                'B', 'C', 'D', 'F', 'I', 'J', 'S', 'Z', 's', 'c' -> input.skipNBytes(2)
                // an enum constant, by the indexes of its type and its name
                'e' -> input.skipNBytes(4)
                // an annotation, by the index of its type, followed by its elements, each by the index of its name
                '@' -> {
                    input.skipNBytes(2)
                    repeat(input.readUnsignedShort()) {
                        input.skipNBytes(2)
                        skipElement(depth + 1)
                    }
                }
                '[' -> repeat(input.readUnsignedShort()) { skipElement(depth + 1) }
                else -> throw IOException("unknown annotation element")
            }
        }
        var isKotlin = false
        repeat(input.readUnsignedShort()) {
            if (utf8[input.readUnsignedShort()] == DefaultKotlinIntrospector.METADATA_DESCRIPTOR) isKotlin = true
            repeat(input.readUnsignedShort()) {
                input.skipNBytes(2)
                skipElement(depth = 0)
            }
        }
        isKotlin
    } catch (_: IOException) {
        true
    } catch (_: IndexOutOfBoundsException) {
        true
    }

    private val Visibility.isOverridable: Boolean
        get() = this != Visibility.PRIVATE && this != Visibility.PRIVATE_TO_THIS && this != Visibility.LOCAL

    /**
     * The type parameters of the [owner], and of its outer classes if it is an inner class,
     * which stay type parameters, as the members are checked in the context of the [owner],
     * the outer classes found by their located names, see [declaration], by the [relocation] of the [owner].
     */
    private fun ownerSubstitution(owner: Owner, relocation: Relocation?): Map<Int, MemberType> = buildMap {
        val typeParameters = generateSequence(owner.kmClass) { kmClass ->
            if (kmClass.isInner) declaration(relocation, outerClassName(kmClass.name)).kotlin else null
        }.flatMap { it.typeParameters }.toList()
        val byId = typeParameters.associateBy { it.id }
        typeParameters.forEach { typeParameter ->
            put(
                typeParameter.id,
                TypeParameterType(
                    "C${typeParameter.id}", false, erasure(typeParameter, byId), isNullableBounded = nullableBounded(typeParameter, byId)
                )
            )
        }
    }

    /**
     * The type parameters of the [kmClass], and of its outer classes if it is an inner class,
     * mapped to the type arguments of the [supertype], and of its outer types,
     * or to the erasures of their bounds if the [supertype] is a raw supertype of a Java class,
     * like `Comparable` in `class C implements Comparable`, as [javaSubstitution] does for a Java class.
     */
    private fun supertypeSubstitution(
        relocation: Relocation?,
        kmClass: KmClass,
        supertype: ClassType
    ): Map<Int, MemberType> = buildMap {
        val declarations = generateSequence(kmClass) { declaration ->
            if (declaration.isInner) declaration(relocation, outerClassName(declaration.name)).kotlin else null
        }.toList()
        // the outer type of a raw inner type is raw as well
        if (supertype.isRaw) {
            val typeParameters = declarations.flatMap { it.typeParameters }.associateBy { it.id }
            typeParameters.values.forEach { typeParameter ->
                put(typeParameter.id, erasedBound(typeParameter, typeParameters)?.copy(nullable = null) ?: UnknownType)
            }
            return@buildMap
        }
        var type: ClassType? = supertype
        declarations.forEach { declaration ->
            declaration.typeParameters.forEachIndexed { index, typeParameter ->
                put(typeParameter.id, type?.arguments?.getOrNull(index)?.type ?: UnknownType)
            }
            type = type?.outer
        }
    }

    private fun outerClassName(name: String): String = name.substringBeforeLast('.')

    private fun erasure(typeParameter: KmTypeParameter, typeParameters: Map<Int, KmTypeParameter>): String? =
        erasedBound(typeParameter, typeParameters)?.let { normalizedName(it.name) }

    /**
     * The raw type a [typeParameter] is erased to: its first bound, or the bound of the type parameter bounding it,
     * with unknown type arguments, or `null` if unknown, like for an array bound.
     *
     * @param typeParameters the type parameters in scope, by their ids, which can bound the [typeParameter].
     */
    private fun erasedBound(typeParameter: KmTypeParameter, typeParameters: Map<Int, KmTypeParameter>): ClassType? {
        val bound = typeParameter.upperBounds.firstOrNull() ?: return ClassType("kotlin/Any")
        return when (val classifier = bound.classifier) {
            is KmClassifier.Class -> if (classifier.name == "kotlin/Array") null else ClassType(
                name = classifier.name,
                arguments = bound.arguments.map { TypeArgument(null, UnknownType) }
            )
            is KmClassifier.TypeParameter -> typeParameters[classifier.id]
                ?.takeIf { it !== typeParameter }
                ?.let { erasedBound(it, typeParameters - typeParameter.id) }
            is KmClassifier.TypeAlias -> null
        }
    }

    /**
     * The type parameters of a member, matched by their position, by their ids,
     * resolved once per member, as the member types might refer to them many times.
     */
    private fun memberTypeParameters(
        typeParameters: List<KmTypeParameter>,
        substitution: Map<Int, MemberType> = emptyMap()
    ): Map<Int, TypeParameterType> {
        if (typeParameters.isEmpty()) return emptyMap()
        val byId = typeParameters.associateBy { it.id }
        return typeParameters.withIndex().associate { (index, typeParameter) ->
            typeParameter.id to TypeParameterType(
                "F$index", false, erasure(typeParameter, byId), isNullableBounded = nullableBounded(typeParameter, byId, substitution)
            )
        }
    }

    /**
     * Whether the [typeParameter] is of nullable bounds only, see [TypeParameterType.isNullableBounded]:
     * of none, or each nullable, or a type parameter of nullable bounds, of the [typeParameters] in scope,
     * or of the class, as substituted by the [substitution], but not when a bound cannot be told.
     */
    private fun nullableBounded(
        typeParameter: KmTypeParameter,
        typeParameters: Map<Int, KmTypeParameter>,
        substitution: Map<Int, MemberType> = emptyMap(),
        visited: Set<Int> = emptySet()
    ): Boolean = typeParameter.upperBounds.all { bound ->
        bound.isNullable || (bound.classifier as? KmClassifier.TypeParameter)?.id?.let { id ->
            val bounding = typeParameters[id]
            when {
                id in visited || id == typeParameter.id -> false
                bounding != null -> nullableBounded(bounding, typeParameters, substitution, visited + typeParameter.id)
                else -> when (val substituted = substitution[id]) {
                    is TypeParameterType -> substituted.nullable == true || substituted.isNullableBounded
                    is ClassType -> substituted.nullable == true
                    else -> false
                }
            }
        } == true
    }

    /**
     * Resolves a Kotlin [type] of a member, substituting the type parameters of its class.
     *
     * @param typeParameters the type parameters of the member itself, as resolved by [memberTypeParameters].
     */
    private fun kotlinType(
        type: KmType,
        substitution: Map<Int, MemberType>,
        typeParameters: Map<Int, TypeParameterType> = emptyMap()
    ): MemberType = when (val classifier = type.classifier) {
        is KmClassifier.Class -> suspendFunctionType(type, substitution, typeParameters) ?: ClassType(
            name = classifier.name,
            arguments = type.arguments.map { projection ->
                val argumentType = projection.type
                if (argumentType == null) {
                    TypeArgument(null, UnknownType)
                } else {
                    TypeArgument(projection.variance, kotlinType(argumentType, substitution, typeParameters))
                }
            },
            nullable = type.isNullable,
            outer = type.outerType?.let { kotlinType(it, substitution, typeParameters) as? ClassType }
        )
        is KmClassifier.TypeParameter -> typeParameters[classifier.id]?.let { typeParameter ->
            typeParameter.copy(nullable = type.isNullable, isDefinitelyNonNull = type.isDefinitelyNonNull && typeParameter.isNullableBounded)
        }
            ?: substitution[classifier.id]?.withNullability(type)
            ?: UnknownType
        // the metadata refers to the expanded type, an alias is not expected here
        is KmClassifier.TypeAlias -> UnknownType
    }

    /**
     * A suspend function type, like `suspend (String) -> Int`, stored in the metadata
     * as `Function2<String, Continuation<Int>, Any?>`, resolved as `SuspendFunction1<String, Int>`,
     * so that its arguments are the parameter types and the return type, like of a function type.
     */
    private fun suspendFunctionType(
        type: KmType,
        substitution: Map<Int, MemberType>,
        typeParameters: Map<Int, TypeParameterType>
    ): ClassType? {
        if (!type.isSuspend) return null
        val functionType = type.decodeRuntimeFunctionType() ?: return null
        return ClassType(
            name = FunctionTypeKind.SUSPEND_FUNCTION.metadataName(functionType.parameters.size),
            arguments = (functionType.parameters + functionType.returnType).map {
                TypeArgument(KmVariance.INVARIANT, kotlinType(it, substitution, typeParameters))
            },
            nullable = type.isNullable
        )
    }

    /**
     * A substituted type argument, nullable when it is used as nullable, like `T?`.
     */
    private fun MemberType.withNullability(use: KmType): MemberType = when (this) {
        is ClassType -> when {
            use.isDefinitelyNonNull -> copy(nullable = false)
            use.isNullable -> copy(nullable = true)
            else -> this
        }
        is TypeParameterType -> when {
            use.isDefinitelyNonNull -> copy(nullable = false, isDefinitelyNonNull = isDefinitelyNonNull || isNullableBounded)
            use.isNullable -> copy(nullable = true, isDefinitelyNonNull = false)
            else -> this
        }
        UnknownType -> this
    }

    /**
     * Whether the types are the same, an unknown type matching any other one.
     * The nullability, the variance and the mutability of a collection type is not known for a type coming from Java.
     *
     * @param relocation the relocation of the classes the overriding class refers to, see [variancesMatch].
     * @param onlyKnownTypes whether an unknown type matches no type, except for a star projection, which is known.
     */
    private fun typesMatch(a: MemberType, b: MemberType, relocation: Relocation?, onlyKnownTypes: Boolean): Boolean = when {
        a == UnknownType || b == UnknownType -> !onlyKnownTypes
        a is ClassType && b is ClassType -> {
            val isFlexibleNullability = a.isFlexible || b.isFlexible
            // a type coming from Java is of either mutability and variance, also annotated
            val flexible = isFlexibleNullability || a.isJavaAnnotated || b.isJavaAnnotated
            fun name(name: String) = if (flexible) normalizedName(name) else name
            fun namesMatch(a: String?, b: String?) = a != null && b != null && name(a) == name(b)
            val namesMatch = namesMatch(a.name, b.name) || namesMatch(a.unlocatedName, b.name) ||
                namesMatch(a.name, b.unlocatedName)
            namesMatch &&
                (isFlexibleNullability || a.nullable == b.nullable) &&
                a.arguments.size == b.arguments.size &&
                a.arguments.zip(b.arguments).withIndex().all { (index, arguments) ->
                    val (x, y) = arguments
                    if (x.type == UnknownType || y.type == UnknownType) {
                        !onlyKnownTypes || x.variance == null || y.variance == null
                    } else {
                        (flexible || variancesMatch(relocation, a.name, index, x.variance, y.variance)) &&
                            typesMatch(x.type, y.type, relocation, onlyKnownTypes)
                    }
                }
        }
        // and so is the definitely not nullable type of one of nullable bounds, like `T & Any`, another type than `T`
        a is TypeParameterType && b is TypeParameterType ->
            a.key == b.key && (a.nullable == null || b.nullable == null ||
                (a.nullable == b.nullable && a.isDefinitelyNonNull == b.isDefinitelyNonNull))
        else -> false
    }

    /**
     * Whether the use-site variances of a type argument are the same,
     * a redundant one, like `List<out String>`, being the same as none,
     * as declared by the class of the [className], found by its located name, see [declaration],
     * by the [relocation] of the overriding class.
     */
    private fun variancesMatch(relocation: Relocation?, className: String, index: Int, a: KmVariance?, b: KmVariance?): Boolean {
        if (a == b) return true
        if (a == null || b == null) return false
        val declared = declaration(relocation, className).kotlin?.typeParameters?.getOrNull(index)?.variance
        fun effective(variance: KmVariance) = if (variance == declared) KmVariance.INVARIANT else variance
        return effective(a) == effective(b)
    }

    /**
     * Whether the type of a Java method parameter, [overridden], is a type variable of its class given a nullable type by Kotlin,
     * like the `CharSequence?` of the `E` of `JavaBox<CharSequence?>`, or the `Y?` of `JavaBox<Y?>`, no platform type,
     * which an [overriding] parameter not nullable does not override, as verified with kotlinc 2.4.21,
     * though of the same erasure, unlike a type annotated nullable by Java.
     */
    private fun isNullableGivenByKotlin(overridden: MemberType, overriding: MemberType): Boolean {
        val isGivenNullable = when (overridden) {
            is ClassType -> overridden.nullable == true && !overridden.isJavaAnnotated && !overridden.isJavaPrimitive
            is TypeParameterType -> overridden.nullable == true && !overridden.isOfFunction
            UnknownType -> false
        }
        return isGivenNullable && when (overriding) {
            is ClassType -> overriding.nullable == false
            is TypeParameterType -> overriding.nullable == false
            UnknownType -> false
        }
    }

    /**
     * Whether the type of a Java method parameter, [overridden], has the same erasure as the [overriding] one,
     * a Java primitive type matching only a non-nullable class type, as a nullable one is boxed on the JVM.
     * A type parameter never matches a primitive type: one with a nullable bound, like `T : Int?`, is boxed,
     * and one with a non-nullable bound, like `T : Int`, would be an accidental override rejected by the compiler.
     */
    private fun erasuresMatch(overridden: MemberType, overriding: MemberType): Boolean {
        if (overridden is ClassType && overridden.isJavaPrimitive &&
            (overriding is TypeParameterType || (overriding is ClassType && overriding.nullable == true))
        ) return false
        val erasureA = erasure(overridden) ?: return true
        val erasureB = erasure(overriding) ?: return true
        return erasureA == erasureB || unlocatedErasure(overridden) == erasureB || kotlinErasure(erasureA, erasureB) == erasureB
    }

    /**
     * The [erasure] of a type of a Java method, named by its JVM name, as the Kotlin class found there names itself by its own metadata,
     * which a relocation does not rewrite, see [kotlinNameOf], like `p/ext/Event` of `p/app/shaded/p/ext/Event`,
     * also when nothing tells the relocation, like to a class whose class file refers to no relocated class of its own,
     * or `null` if it is not a Kotlin class, looked up only when it is of the simple name of the [overriding] erasure,
     * which a relocated class keeps.
     */
    private fun kotlinErasure(erasure: String, overriding: String): String? {
        if (erasure.substringAfterLast('/') != overriding.substringAfterLast('/')) return null
        val name = erasure.trimStart('[')
        val kotlinName = kotlinNameOf(name) ?: return null
        return erasure.substring(0, erasure.length - name.length) + normalizedName(kotlinName)
    }

    /**
     * The name of the class the [type] is erased to on the JVM, or `null` if unknown.
     */
    private fun erasure(type: MemberType): String? = when (type) {
        is ClassType -> if (type.name == "kotlin/Array") {
            type.arguments.singleOrNull()?.type?.let { erasure(it) }?.let { "[$it" }
        } else {
            functionTypeErasure(type.name) ?: normalizedName(type.name)
        }
        is TypeParameterType -> type.erasure
        UnknownType -> null
    }

    /**
     * The name the Kotlin metadata would refer to the class the [type] is erased to by, if it might be relocated,
     * see [ClassType.unlocatedName] and [TypeParameterType.unlocatedErasure], or `null` if unknown, or not relocated.
     */
    private fun unlocatedErasure(type: MemberType): String? = when (type) {
        is ClassType -> if (type.name == "kotlin/Array") {
            type.arguments.singleOrNull()?.type?.let { unlocatedErasure(it) }?.let { "[$it" }
        } else {
            type.unlocatedName?.let { functionTypeErasure(it) ?: normalizedName(it) }
        }
        is TypeParameterType -> type.unlocatedErasure
        UnknownType -> null
    }

    /**
     * The JVM erasure of a function type: `kotlin/reflect/KFunction` for the `KFunctionN` types,
     * and `kotlin/FunctionN+1` for a suspend function type resolved by [suspendFunctionType],
     * as it takes a trailing `Continuation`.
     */
    private fun functionTypeErasure(name: String): String? {
        val functionTypeName = parseFunctionTypeName(name) ?: return null
        return when (functionTypeName.kind) {
            FunctionTypeKind.FUNCTION_REFERENCE, FunctionTypeKind.SUSPEND_FUNCTION_REFERENCE -> "kotlin/reflect/KFunction"
            FunctionTypeKind.SUSPEND_FUNCTION -> FunctionTypeKind.FUNCTION.metadataName(functionTypeName.arity + 1)
            FunctionTypeKind.FUNCTION -> null
        }
    }

    /**
     * The name of a read-only collection type for a mutable one, as Java does not tell them apart,
     * and the name of a function type for its JVM interface, like `kotlin/jvm/functions/Function1`.
     */
    private fun normalizedName(name: String): String = when {
        name.startsWith("kotlin/collections/") -> name.replace("/Mutable", "/").replace(".Mutable", ".")
        else -> functionTypeOfJvmInterface(name) ?: name
    }

    private fun declaration(name: String): Declaration =
        declarationCache.getOrPutUnlessTransient(name) { findDeclaration(name) }

    /**
     * The relocation of the classes the [owner] refers to, like by shading, or `null` if none is known to be relocated:
     * of the [owner] itself, with the classes of its package, see [Owner.relocation],
     * and of its dependencies, which a shading tool relocates also when the [owner] is not, like the libraries of an app,
     * see [Relocation.withDependencies], rewriting the class file of the [owner], but not its metadata.
     * They are told by the names the class file refers to the direct supertypes by, compared with the metadata names,
     * a relocated class keeping its simple name, like `shaded/com/example/Base` of `com/example/Base`,
     * and only then, as they might be of other packages, or of the root package, relocated class by class,
     * by the JVM methods of the [owner], compared with the JVM signatures of its metadata, see [relocatedSignatureNames],
     * so that the class file is not read otherwise, unless they are scanned for the dependencies of indirect supertypes,
     * like of an app class extending another one, or implementing a Java interface of the app, taking the relocated types,
     * when [scanSignatures], and the metadata signatures refer to a class which might be relocated, see [collectOverridables],
     * and only then by the class files of the [supertypeClasses] too, when the JVM methods tell a relocation they cannot pair,
     * or tell some, while a supertype which might be relocated [isMissing] still, see [relocatedSupertypeNames],
     * and by the [indirectSupertypeDependencies], which the Kotlin supertypes reached tell of their own supertypes,
     * see [CollectedOverridables.supertypeDependencies].
     * The direct supertypes the class file refers to by their metadata names are excluded from the relocation,
     * so that they are not looked up by a guessed relocated name first, like the one of the prefix of the [owner].
     * A class might be told relocated alone into a subpackage of its relocated package, see `apartCandidates`,
     * only when the relocation then explains every JVM method naming it, see `isExplaining` of `toldApart`:
     * a JVM method of no member naming it, like one a bytecode tool adds, or the overload of a function whose descriptor is malformed,
     * leaves the relocation unconfirmed, and the classes are then told as if no `apartCandidates` were relocated alone, as before #380,
     * while the direct supertypes relocated apart from their packages still are.
     * A class which only the static methods of the `@JvmStatic` functions of the companion object name is told relocated alone
     * only when the relocation then explains every other JVM method too, see `explainsAll`,
     * and when they name it where a signature of the companion object takes it, see `isExplainedWhereNaming`,
     * while the classes a JVM package two packages are relocated to, like p/lib/ and p/ext/ to s/lib/, contains,
     * are told one by one next to a class told relocated alone, see `mergedDependencies` of `toldRelocation`.
     * This is a fallback, not a rule telling how the class is relocated: the classpath tells no relocation which explains
     * every JVM method, and the class is still listed, by the relocation told without the classes relocated alone,
     * though the listing then might miss an override, or take one for a shrunk override, unexplained,
     * as a listing which cannot be explained still beats no listing.
     *
     * @param reader reads the class file of the [owner] once, for both scans, and for its JVM methods.
     */
    private fun relocation(
        owner: Owner,
        reader: OwnerClassFileReader,
        scanSignatures: Boolean = false,
        supertypeClasses: List<Pair<String, KmClass>> = emptyList(),
        isMissing: Boolean = false,
        indirectSupertypeDependencies: Map<String, String> = emptyMap()
    ): OwnerRelocation {
        val own = owner.relocation
        if (builtinClasses()[owner.kmClass.name] === owner.kmClass) return OwnerRelocation(own)
        // the JVM methods of the owner, compared with its members, keep the static methods of the companion object,
        // which keep a member next to one of its shape from being taken for a shrunk override, see isShrunk
        fun classFile(declared: List<DeclaredMethod>?) =
            if (reader.isRead) ownerClassFile(owner.name, reader.bytes, declared?.plus(reader.companionDelegates())) else null
        val jvmSupertypes = jvmSupertypeNames(owner.name) { reader.content() }
            ?: return OwnerRelocation(own, classFile(reader.declaredMethods()))
        val metadataSupertypes = owner.kmClass.relocatableSupertypes()
        val jvmSupertypeNames = jvmSupertypes.names
        val excluded = metadataSupertypes.filterKeys { it in jvmSupertypeNames }.values.toSet()
        // the relocation of the owner might already tell the classes relocated with it
        fun Map<String, String>.notRelocatedByOwner() = filter { (metadataName, jvmName) ->
            own?.located(metadataName)?.let { packageOf(it) } != packageOf(jvmName)
        }
        // the ones the Kotlin supertypes reached tell, of the supertypes they have in common, are told by the class itself,
        // and so are the ones of a package which the class itself tells relocated elsewhere, as a package relocated to two is not told
        val directSupertypeDependencies = jvmSupertypes.relocatedFrom(owner.kmClass)
        // and the ones next to a supertype of their package left out, telling only their own classes, see relocatedApartFrom
        // also when the prefix of the owner only guesses them, like shaded/lib/sub/Listener next to lib/sub/X left out
        val directApartDependencies = jvmSupertypes.relocatedApartFrom(owner.kmClass).filter { (metadataName, jvmName) ->
            own?.takeIf { it.tells(metadataName) }?.located(metadataName)?.let { packageOf(it) } != packageOf(jvmName)
        }.toList()
        // by the packages relocated elsewhere than to the root package, whose classes are relocated one by one
        val directPackages = directSupertypeDependencies.map { (metadataName, jvmName) -> packageOf(metadataName) to packageOf(jvmName) }
            .filter { (metadataPackage, jvmPackage) -> metadataPackage.isNotEmpty() && jvmPackage.isNotEmpty() }
            .uniquePairs()
        fun Map<String, String>.notRelocatedElsewhereBy(packages: Map<String, String>) = filter { (metadataName, jvmName) ->
            val relocated = packages[packageOf(metadataName)]
            relocated == null || packageOf(jvmName).let { it.isEmpty() || it == relocated }
        }
        // while a direct supertype relocated like the prefix of the owner only guesses is told all the same, like lib/sub/Listener
        // named shaded/lib/sub/Listener by the class file of shaded/app/Owner, next to lib/Base named s1/Base,
        // as the relocation of lib/ to s1/ would look it up in s1/sub/ otherwise, the more specific package,
        // unless another direct supertype of its package is told relocated elsewhere, like lib/Base in s1/ next to lib/Listener,
        // which would tell its package relocated to two: then the guess of the prefix leaves it out of the dependencies here,
        // and the package told, lib/ to s1/, has it told one by one, as named shaded/lib/Listener, see splitDependencies
        fun isToldAlone(metadataName: String, jvmName: String) = directSupertypeDependencies.none { (otherName, otherJvmName) ->
            packageOf(otherName) == packageOf(metadataName) && packageOf(otherJvmName) != packageOf(jvmName)
        }
        val supertypeDependencies =
            (indirectSupertypeDependencies.notRelocatedElsewhereBy(directPackages) - directSupertypeDependencies.keys).notRelocatedByOwner() +
                directSupertypeDependencies.filter { (metadataName, jvmName) ->
                    val told = if (isToldAlone(metadataName, jvmName)) own?.takeIf { it.tells(metadataName) } else own
                    told?.located(metadataName)?.let { packageOf(it) } != packageOf(jvmName)
                }
        val signatures = owner.kmClass.jvmSignatures()
        // neither a built-in type, nor a JDK class, nor a class the relocation of the owner already tells, is told,
        // the prefix of the owner only guessing the relocation of the other packages, like not of one relocated to the root package
        if (supertypeDependencies.isEmpty() && directApartDependencies.isEmpty() && (!scanSignatures || signatures.none { signature ->
                methodClassNames(signature).any { it.isRelocatable && own?.tells(it) != true }
            })
        ) {
            // unless a supertype the class file does not tell is looked up by the relocation of the owner where another class is,
            // like lib/sub/Listener in s1/sub/ of lib/Impl found as s1/Impl, see misplacedSupertypes below
            val misplaced = if (own == null) emptyMap() else jvmSupertypes.misplacedSupertypes(owner.kmClass, emptyMap(), emptyMap(), own)
            val declaredTopLevelClasses = misplaced.values.mapTo(HashSet()) { Relocation.topLevelClassOf(internalNameOf(it)) }
            return OwnerRelocation(
                own?.withDependencies(
                    emptyMap(), excluded + misplaced.keys + declaredTopLevelClasses,
                    excludedOuters = declaredTopLevelClasses, untoldOuters = misplaced.keys
                ),
                if (reader.isRead) classFile(reader.declaredMethods()) else null,
                metadataNamedSupertypes = excluded
            )
        }
        val declared = reader.declaredMethods()
        // the classes the relocation of the owner names so, or the packages the supertypes tell relocated,
        // like p/lib/ to p/app/shaded/p/lib/, but not their subpackages, which might be relocated elsewhere,
        // like p/lib/sub/ to the root package, and not the root package, relocated class by class
        fun explainedBy(dependencies: Map<String, String>): (String, String) -> Boolean {
            val packages = dependencies.map { (metadataName, jvmName) -> packageOf(metadataName) to packageOf(jvmName) }
                .filterTo(HashSet()) { (metadataPackage, jvmPackage) -> metadataPackage.isNotEmpty() && jvmPackage.isNotEmpty() }
            return { metadataName, jvmName ->
                own?.located(metadataName) == jvmName || ((packageOf(metadataName) to packageOf(jvmName)) in packages &&
                    metadataName.substringAfterLast('/') == jvmName.substringAfterLast('/'))
            }
        }
        // the static methods of the @JvmStatic functions of the companion object, which are the JVM methods of no member of the class,
        // see withoutCompanionDelegates, are still paired with its signatures as before, as pairing them with the signatures
        // of the companion object instead tells more classes, which turned listings of other layouts wrong
        val delegates = reader.companionDelegates()
        val pairedMethods = declared.orEmpty() + delegates
        val firstSignatureNames = relocatedSignatureNames(signatures, pairedMethods, own, explainedBy(supertypeDependencies))
        // when the JVM methods tell a relocation, but not which one, like of overloads of the same shape,
        // or tell some, but not the one of a supertype not found, like of overloads telling only lib/Event relocated to the root package,
        // the class files of the supertypes reached, like app/Mid implementing the relocated lib/Listener, might tell it,
        // read only then, so that a class which is not relocated does not read them
        // a class paired with a class the metadata refers to by the same name tells no relocation, like of a JVM method of no member,
        // like a @JvmOverloads one, paired with a shrunk one of its shape
        val metadataClassNames by lazy(LazyThreadSafetyMode.NONE) { signatures.flatMapTo(HashSet()) { methodClassNames(it) } }
        val tellsTooLittle = firstSignatureNames.isAmbiguous ||
            (isMissing && firstSignatureNames.names.values.any { it !in metadataClassNames })
        val supertypeClassDependencies = if (scanSignatures && tellsTooLittle) {
            relocatedSupertypeNames(supertypeClasses).notRelocatedByOwner()
        } else {
            emptyMap()
        }
        // which then explain more of the JVM methods, so that the other ones might be paired, see relocatedSignatureNames
        val signatureNames = if (supertypeClassDependencies.isEmpty()) firstSignatureNames else {
            relocatedSignatureNames(signatures, pairedMethods, own, explainedBy(supertypeDependencies + supertypeClassDependencies))
        }
        // a class which the JVM methods name by the name of a class of a subpackage, as the package of a direct supertype is relocated,
        // like p/lib/Event named p/app/shaded/p/lib/sub/Event, the name of p/lib/sub/Event, next to p/lib/JListener
        // named p/app/shaded/p/lib/JListener, is not told with its package: it is paired with a JVM method of no member, whose classes
        // are not Kotlin ones telling their names, and would leave p/lib/, relocated to two packages, not told at all;
        // a class named otherwise, like p/lib/Other named zz/Other, relocated apart from its package, is told as before
        val signatureClassNames = signatureNames.names.notRelocatedByOwner()
        val subpackageNamed = signatureClassNames.filter { (metadataName, jvmName) ->
            val directPackage = directPackages[packageOf(metadataName)] ?: return@filter false
            jvmName.startsWith("$directPackage/") && packageOf(jvmName) != directPackage
        }
        // unless no class is found by the name its package would give it, like p/app/shaded/p/lib/Event, or only a Kotlin class
        // telling another name by its own metadata, relocated there, and the JVM methods name no other class so, nor a static one it:
        // then the class might be relocated alone, apart from its package, into the subpackage, like p/lib/Event
        // to p/app/shaded/p/lib/ev/Event, or be missing, which the JVM method cannot tell apart, and it is told alone,
        // see relocatedApart, so that its member is not taken for a shrunk one, an override, next to its own JVM method
        val namedClasses = signatureClassNames.entries.groupingBy { it.value }.eachCount()
        // nor does a static method name it, which might be the one of a @JvmStatic function of the companion object, of no member,
        // unless it is the one of a default argument, or of a lambda, see isCompilerHelper
        val staticClassNames by lazy(LazyThreadSafetyMode.NONE) {
            declared.orEmpty().filter { it.isStatic && !it.isCompilerHelper }
                .flatMapTo(HashSet()) { methodClassNames(it.name + it.descriptor) }
        }
        // and so might a class left in a subpackage of its own package, which the supertypes tell relocated elsewhere,
        // like p/lib/Event named p/lib/zz/Event next to p/lib/JListener named s/lib/JListener,
        // when no other class of its package is paired with that subpackage; told as before unless relocated alone,
        // and only when the JVM methods pair every class of its package the signatures name, as the package told
        // would locate a class not paired there, like p/lib/Event at s/lib/Event, next to p/lib/Other named p/lib/yy/Other
        val pairedPackages by lazy(LazyThreadSafetyMode.NONE) {
            if (signatureNames.isAmbiguous) return@lazy emptySet()
            val named = signatures.flatMap { methodClassNames(it) }.filter { it.isRelocatable }.groupBy { packageOf(it) }
            named.filterValues { names -> names.all { it in signatureClassNames || it in directSupertypeDependencies } }.keys
        }
        val leftNamed = signatureClassNames.filter { (metadataName, jvmName) ->
            val directPackage = directPackages[packageOf(metadataName)] ?: return@filter false
            if (packageOf(metadataName) !in pairedPackages) return@filter false
            metadataName !in subpackageNamed && packageOf(jvmName).let { it != directPackage && it.startsWith(packageOf(metadataName) + "/") } &&
                signatureClassNames.none { (otherName, otherJvmName) ->
                    otherName != metadataName && packageOf(otherName) == packageOf(metadataName) && packageOf(otherJvmName) == packageOf(jvmName)
                }
        }
        val apartCandidates = (subpackageNamed + leftNamed).filter { (metadataName, jvmName) ->
            if (namedClasses.getValue(jvmName) > 1 || jvmName in staticClassNames) return@filter false
            val failureCount = transientFailures.count()
            val found = declaration(inPackage(directPackages.getValue(packageOf(metadataName)), metadataName.substringAfterLast('/')))
            val isAnotherClass = !found.isFound || found.kotlin?.name.let { it != null && internalNameOf(it) != metadataName }
            isAnotherClass && transientFailures.count() == failureCount
        }.toList()

        val signatureSet = signatures.toHashSet()
        val overloadSignatures by lazy(LazyThreadSafetyMode.NONE) { owner.kmClass.jvmOverloads() }
        // whether every JVM method of the class, but for a compiler helper and a static one, is the one of a signature
        fun Relocation?.explainsAll() = declared.orEmpty().asSequence().filter { !it.isCompilerHelper && !it.isStatic }
            .map { it.name + it.descriptor }
            .all { jvmMethod -> this?.unlocatedDescriptor(jvmMethod).let { it in signatureSet || it in overloadSignatures } }
        fun OwnerRelocation.explainsAll() = relocation.explainsAll()

        fun toldRelocation(apartCandidates: List<Pair<String, String>>): OwnerRelocation {
            val apartDependencies = apartCandidates + directApartDependencies
            val signatureDependencies = signatureClassNames.filterKeys { it !in subpackageNamed } - apartCandidates.map { it.first }.toSet()
            // nor is a class which a Kotlin supertype reached tells relocated from a package which the JVM methods of the class itself
            // tell relocated elsewhere, like a library referring to its own copy of another one, as they were not told before
            val signaturePackages = signatureDependencies.map { (metadataName, jvmName) -> packageOf(metadataName) to packageOf(jvmName) }
                .filter { (metadataPackage, jvmPackage) -> metadataPackage.isNotEmpty() && jvmPackage.isNotEmpty() }
                .uniquePairs()
            val toldSupertypeDependencies = supertypeDependencies.filter { (metadataName, jvmName) ->
                directSupertypeDependencies[metadataName] == jvmName ||
                    signaturePackages[packageOf(metadataName)].let { it == null || packageOf(jvmName).let { name -> name.isEmpty() || name == it } }
            }
            // a class paired with another one by the supertypes, and by the JVM methods, is told by neither
            val dependencies = (toldSupertypeDependencies.toList() + signatureDependencies.toList() +
                supertypeClassDependencies.toList()).uniquePairs()
            if (dependencies.isEmpty() && apartDependencies.isEmpty()) {
                return OwnerRelocation(own?.withDependencies(emptyMap(), excluded), classFile(declared), metadataNamedSupertypes = excluded)
            }
            // the root package, containing every other one, is relocated class by class, like a class relocated apart from its package
            val rootDependencies = dependencies.toList().filter { (metadataName, jvmName) ->
                packageOf(metadataName).isEmpty() || packageOf(jvmName).isEmpty()
            } + apartDependencies
            val packagePairs = dependencies.map { (metadataName, jvmName) -> packageOf(metadataName) to packageOf(jvmName) }
            // a package relocated to more than one other package cannot be told, unless the other one is the root package,
            // whose classes are relocated one by one, see classes below, like lib/Event to Event, next to lib/Other to shaded/lib/Other
            fun List<Pair<String, String>>.toldPackages() =
                filter { (metadataPackage, jvmPackage) -> metadataPackage.isNotEmpty() && jvmPackage.isNotEmpty() }.uniquePairs()
            val namesEachSupertype = jvmSupertypes.namesEach(owner.kmClass)
            // unless the other ones are only the ones of direct supertypes, told one by one then, see splitDependencies below,
            // like p/lib/JListener named s/lib/api/JListener next to the classes of p/lib/ the JVM methods name in s/lib/,
            // at least two top-level classes of packages, as the JVM method of one might be paired wrong, like p/lib/JEv with s/lib/sub/JEv,
            // and only when the JVM methods pair every class of it the signatures name, see pairedPackages,
            // as the package told would locate a class not paired there, like p/lib/Event named s/lib/ev/Event, at s/lib/Event
            val toldPackages = packagePairs.toldPackages().let { told ->
                if (!namesEachSupertype) return@let told
                val notDirect = dependencies.filter { (metadataName, jvmName) -> directSupertypeDependencies[metadataName] != jvmName }
                val notDirectCounts = notDirect.filter { (_, jvmName) -> packageOf(jvmName).isNotEmpty() }
                    .keys.map { Relocation.topLevelClassOf(internalNameOf(it)) }.distinct().groupingBy { packageOf(it) }.eachCount()
                told + notDirect.map { (metadataName, jvmName) -> packageOf(metadataName) to packageOf(jvmName) }.toldPackages()
                    .filterKeys { it !in told && (notDirectCounts[it] ?: 0) >= 2 && it in pairedPackages }
            }
            // a JVM package two packages are told relocated to, like p/lib/ and p/ext/ to s/lib/, translates neither back,
            // so that a class of it a Java supertype names, like s/lib/Event, is not told when missing:
            // a package told only by direct supertypes then, like p/lib/ by p/lib/JListener named s/lib/JListener,
            // whose other classes the signatures name are all told one by one, like p/lib/Event left in p/lib/zz/,
            // has its direct supertypes told one by one, see splitDependencies below, and the other package translated back;
            // unless a class the signatures name is told by the package alone, like p/lib/Event not told relocated alone,
            // which it would no longer locate
            val signatureClassNamesOf by lazy(LazyThreadSafetyMode.NONE) {
                signatures.flatMap { methodClassNames(it) }.groupBy { packageOf(it) }
            }
            val toldTopLevelClasses by lazy(LazyThreadSafetyMode.NONE) {
                (directSupertypeDependencies.keys + apartDependencies.map { it.first } + rootDependencies.map { it.first })
                    .mapTo(HashSet()) { Relocation.topLevelClassOf(it) }
            }
            val directOnlyPackages = if (!namesEachSupertype) emptySet() else {
                val notDirectPackages = dependencies.filter { (metadataName, jvmName) -> directSupertypeDependencies[metadataName] != jvmName }
                    .mapTo(HashSet()) { (metadataName, _) -> packageOf(metadataName) }
                toldPackages.entries.groupBy({ it.value }, { it.key }).values.filter { it.size > 1 }.flatMap { metadataPackages ->
                    val (direct, notDirect) = metadataPackages.partition { it !in notDirectPackages }
                    if (notDirect.size == 1) direct else emptyList()
                }.filterTo(HashSet()) { metadataPackage ->
                    signatureClassNamesOf[metadataPackage].orEmpty().all { Relocation.topLevelClassOf(it) in toldTopLevelClasses }
                }
            }
            val packages = toldPackages - directOnlyPackages
            // the other classes of a package relocated to the root package are found there too, but not translated back,
            // as a class of the root package might not be relocated
            val rootPackages = packagePairs.filter { (metadataPackage, jvmPackage) -> metadataPackage.isNotEmpty() && jvmPackage.isEmpty() }
                .mapTo(HashSet()) { it.first }
            // while the direct supertypes of such a package are told one by one, like lib/Base in s1/ next to lib/Listener in s2/,
            // by the names the class file refers to them by, when it names each of its supertypes by the name of a class,
            // as one left out, or named like an array type, might be of the simple name of a class paired, like an interface added,
            // see JvmSupertypes.relocatedFrom
            // and so is one which the prefix of the owner guesses where the class file names it, left out of the dependencies,
            // like lib/Listener named shaded/lib/Listener by shaded/app/Owner, next to lib/Base named s1/Base,
            // as the package told would look it up in s1/ otherwise, also through an enclosing package, like lib/sub/Listener
            // through lib/ to s1/, in s1/sub/, next to lib/sub/ relocated to two packages
            fun toldPackageOf(metadataPackage: String): String? {
                var enclosing = metadataPackage
                while (enclosing.isNotEmpty()) {
                    packages[enclosing]?.let { relocated ->
                        return if (enclosing == metadataPackage) relocated
                        else if (relocated.isEmpty()) null
                        else inPackage(relocated, metadataPackage.substring(enclosing.length + 1))
                    }
                    enclosing = packageOf(enclosing)
                }
                return null
            }
            val splitDependencies = if (!namesEachSupertype) emptyMap() else directSupertypeDependencies.filter { (metadataName, jvmName) ->
                val metadataPackage = packageOf(metadataName)
                val toldPackage = if (dependencies[metadataName] == jvmName) packages[metadataPackage]
                    else if (metadataName in dependencies || own?.located(metadataName) != jvmName) return@filter false
                    else toldPackageOf(metadataPackage) ?: return@filter false
                metadataPackage.isNotEmpty() && toldPackage != packageOf(jvmName) && packageOf(jvmName).isNotEmpty()
            }
            // a JVM package two packages are told relocated to, like p/lib/ and p/ext/ to s/lib/, which translates neither back,
            // has the classes the JVM methods pair in it told one by one, like s/lib/Other of p/lib/Other next to s/lib/Event of p/ext/Event,
            // when a class is told relocated alone, like p/lib/Event to p/lib/zz/Event, which the merged package would leave unexplained,
            // and only when the relocation then explains every JVM method, see explainsAll,
            // and no JVM method names a class of a package told relocated elsewhere, like p/ext/Event next to p/ext/ relocated to s/lib/,
            // which might be another class relocated onto its name, like p/lib/Event, so that the JVM methods might be paired wrong
            val mergedDependencies = if (apartCandidates.isEmpty() ||
                declared.orEmpty().any { method ->
                    methodClassNames(method.name + method.descriptor).any { packages[packageOf(it)].let { told -> told != null && told != packageOf(it) } }
                }
            ) emptyList() else {
                val merged = packages.entries.groupBy({ it.value }, { it.key }).filterValues { it.size > 1 }.keys
                dependencies.filter { (metadataName, jvmName) ->
                    packageOf(jvmName) in merged && packages[packageOf(metadataName)] == packageOf(jvmName)
                }.toList()
            }
            fun classesOf(dependencies: List<Pair<String, String>>) = dependencies.map { (metadataName, jvmName) ->
                Relocation.topLevelClassOf(metadataName) to Relocation.topLevelClassOf(jvmName)
            }.uniquePairs()
            val classes = classesOf(rootDependencies + splitDependencies.toList())
            // a supertype the class file does not tell is not looked up in a relocated package enclosing its own, where another class is,
            // but where the relocation of the owner alone tells, or guesses, like by its prefix, relocated class by class then,
            // or else by its metadata name, while the class declared there, which the class might inherit from otherwise,
            // like through a Java supertype naming it by its JVM name, is not named back by the name of the supertype,
            // nor are the other classes of its top-level class, which the relocation of the supertype relocates as a whole otherwise
            val misplaced = jvmSupertypes.misplacedSupertypes(owner.kmClass, dependencies + directApartDependencies, packages, own)
            // the relocation of the owner telling the place of the class declared there, see misplacedSupertypes, does not relocate it
            fun ownLocated(metadataName: String) = own?.located(metadataName)?.takeIf { it != misplaced[metadataName] }
            val misplacedClasses = misplaced.keys.mapNotNull { metadataName ->
                ownLocated(metadataName)?.let {
                    Relocation.topLevelClassOf(internalNameOf(metadataName)) to Relocation.topLevelClassOf(internalNameOf(it))
                }
            }.toMap()
            val declaredTopLevelClasses = misplaced.values.mapTo(HashSet()) { Relocation.topLevelClassOf(internalNameOf(it)) }
            val notLocated = misplaced.keys.filter { ownLocated(it) == null }
            val notRelocated = excluded + notLocated + declaredTopLevelClasses
            // nor does the relocation tell where the classes nested in such a supertype are, which the relocation of its package
            // only guesses, like s1/sub/Listener${'$'}Callback of lib/sub/Listener.Callback, inherited from the class declared there,
            // so that a Java class naming one by another name, like shaded/lib/sub/Listener${'$'}Callback, is taken by its word
            fun relocationOf(classes: Map<String, String>) = own?.withDependencies(
                packages, notRelocated, classes + misplacedClasses, rootPackages, declaredTopLevelClasses, untoldOuters = notLocated
            ) ?: Relocation.ofDependencies(packages, notRelocated, classes, rootPackages, declaredTopLevelClasses, untoldOuters = notLocated)
            val relocation = if (mergedDependencies.isEmpty()) relocationOf(classes) else {
                relocationOf(classesOf(rootDependencies + splitDependencies.toList() + mergedDependencies)).takeIf { it.explainsAll() }
                    ?: relocationOf(classes)
            }
            return OwnerRelocation(relocation, classFile(declared), hasDependencies = true)
        }

        // each told once, as the steps below may ask for the same apartCandidates again, see toldApart
        val toldRelocations = HashMap<List<Pair<String, String>>, OwnerRelocation>()
        fun told(apartCandidates: List<Pair<String, String>>): OwnerRelocation = toldRelocations.getOrPut(apartCandidates) {
            toldRelocation(apartCandidates)
        }

        if (apartCandidates.isEmpty()) return told(apartCandidates)
        // the classes the static methods of the companion object name are left out still, like next to any other static method,
        // see staticClassNames, unless no other class is told relocated alone then, as telling more classes relocated alone
        // turned the listings of merged packages wrong, like of p/lib/ and p/ext/ relocated to s/lib/,
        // next to p/lib/Event and p/lib/JEv left in two subpackages of p/lib/,
        // unless the relocation told so leaves a JVM method of the class unexplained, see explainsAll below
        val delegateClassNames = delegates.flatMapTo(HashSet()) { methodClassNames(it.name + it.descriptor) }
        val notDelegateNamed = apartCandidates.filter { it.second !in delegateClassNames }
        val companion by lazy(LazyThreadSafetyMode.NONE) { owner.kmClass.companionObject?.let { declaration("${owner.name}.$it").kotlin } }
        val companionSignatures by lazy(LazyThreadSafetyMode.NONE) { companion?.jvmSignatures().orEmpty().toHashSet() }
        val companionOverloads by lazy(LazyThreadSafetyMode.NONE) { companion?.jvmOverloads() }
        // a static method of a @JvmStatic function explains the classes relocated alone it names where they stand
        // as in a signature of the companion object, of its name and arity, while a class of another position is not told,
        // like p/lib/sub/Event of a(Ls/lib/sub/Event;Lp/lib/zz/Event;)V of a(s: p.lib.sub.Event, e: p.lib.Event)
        fun isExplainedWhereNaming(jvmMethod: String, unlocated: String, apartNames: Set<String>): Boolean {
            val name = jvmMethod.substringBefore('(')
            val jvmTypes = descriptorTypes(jvmMethod) ?: return false
            val unlocatedTypes = descriptorTypes(unlocated) ?: return false
            val apartPositions = jvmTypes.indices.filter { index -> methodClassNames("(${jvmTypes[index]}").any { it in apartNames } }
            return companionSignatures.any { signature ->
                signature.substringBefore('(') == name && descriptorTypes(signature)?.let { types ->
                    types.size == jvmTypes.size && apartPositions.all { types[it] == unlocatedTypes[it] }
                } == true
            }
        }
        fun toldApart(candidates: List<Pair<String, String>>): OwnerRelocation? {
            val relocatedApart = told(candidates)
            // only when every JVM method naming such a class is the one of a signature then: when the relocation tells too little
            // of its other classes, like of on(Ls/ext/Event;Ls/lib/ev/Event;)V, with nothing telling p/ext/ relocated to s/ext/,
            // or when a JVM method naming it is the one of no member, but for a compiler helper, the class is not told, as before
            // a JVM method of a @JvmOverloads function, or constructor, is the one of a member too, see jvmOverloads
            val apartNames = candidates.mapTo(HashSet()) { it.second }
            val isExplaining = declared.orEmpty().asSequence().filter { !it.isCompilerHelper }.map { it.name + it.descriptor }
                .filter { jvmMethod -> methodClassNames(jvmMethod).any { it in apartNames } }
                .all { jvmMethod ->
                    relocatedApart.relocation?.unlocatedDescriptor(jvmMethod).let { it in signatureSet || it in overloadSignatures }
                }
            // a fallback, not a rule, see relocation: no apartCandidates are then told relocated alone, not even the ones no such JVM method names,
            // and null is returned, so that a step telling more of them never falls back on dropping the ones an earlier step told
            if (!isExplaining) return null
            // and every static method of a @JvmStatic function of the companion object naming it is the one of its signature,
            // or else the classes such a static method names are not told relocated alone, like next to any other static method,
            // see staticClassNames, while the other ones still are
            val unexplainedNames = delegates.asSequence().map { it.name + it.descriptor }
                .filter { jvmMethod -> methodClassNames(jvmMethod).any { it in apartNames } }
                .filter { jvmMethod ->
                    val unlocated = relocatedApart.relocation?.unlocatedDescriptor(jvmMethod)
                    unlocated !in companionSignatures && companionOverloads?.contains(unlocated) != true &&
                        (unlocated == null || !isExplainedWhereNaming(jvmMethod, unlocated, apartNames))
                }
                .flatMapTo(HashSet()) { methodClassNames(it) }
            if (unexplainedNames.isEmpty()) return relocatedApart
            return toldApart(candidates.filter { it.second !in unexplainedNames })
        }
        val notDelegateApart = toldApart(notDelegateNamed.ifEmpty { apartCandidates }) ?: told(emptyList())
        if (notDelegateNamed.isEmpty() || notDelegateNamed.size == apartCandidates.size) return notDelegateApart
        if (notDelegateApart.explainsAll()) return notDelegateApart
        // a class a static method names, left out, might be the one an override takes, like p/lib/Event missing,
        // left in p/lib/zz/ next to @JvmStatic fun js(e: p.lib.Event), with p/lib/ and p/ext/ relocated to s/lib/:
        // it is told relocated alone too only when the relocation then explains every JVM method, which telling it does not always,
        // like of p/lib/ relocated to p/ext/, the name of the package not relocated, told by the supertype alone then,
        // translating p/ext/Event back to p/lib/Event
        return toldApart(apartCandidates)?.takeIf { it.explainsAll() } ?: notDelegateApart
    }

    /**
     * The [relocation] of the classes a class whose members are checked refers to, see [relocation],
     * and its [classFile], if read to tell it, so that it is not read again for its JVM methods, see [jvmMethods].
     *
     * @param hasDependencies whether the class file tells relocated dependencies, by the names of the supertypes,
     *   or of the JVM methods, which are then always compared with the JVM signatures of the metadata,
     *   see [relocatedSignatureNames].
     * @param metadataNamedSupertypes the direct supertypes the class file names by their metadata names, when it tells no relocation,
     *   which are then the ones its class links, see [collectOverridables].
     */
    private class OwnerRelocation(
        val relocation: Relocation?,
        val classFile: OwnerClassFile? = null,
        val hasDependencies: Boolean = false,
        val metadataNamedSupertypes: Set<String> = emptySet()
    )

    /**
     * Reads the class file of the class of the [name], whose members are checked, see [readClass], only once,
     * for its relocated dependencies, see [relocation], and for its JVM methods, see [ownerClassFile].
     */
    private inner class OwnerClassFileReader(private val owner: Owner) {

        private val name: String = owner.name

        var bytes: ByteArray? = null
            private set

        var isRead: Boolean = false
            private set

        private var content: ClassFileContent? = null

        fun content(): ClassFileContent? {
            if (!isRead) {
                bytes = readClassBytesByMetadataName(name)
                content = bytes?.let { readClass(it) }
                isRead = true
            }
            return content
        }

        private var declared: List<DeclaredMethod>? = null

        private var delegates: List<DeclaredMethod> = emptyList()

        /**
         * The methods declared by the class, see [declaredMethods], read from the class file once, see [content],
         * as the relocation might be told more than once, see [collectOverridables],
         * but the [companionDelegates].
         */
        fun declaredMethods(): List<DeclaredMethod>? {
            declared?.let { return it }
            val methods = declaredMethods(name, content()?.methods)
            return withoutCompanionDelegates(name, owner.kmClass.companionObject, methods).also { withoutDelegates ->
                declared = withoutDelegates
                if (methods != null && withoutDelegates != null && withoutDelegates.size != methods.size) {
                    delegates = methods - withoutDelegates.toSet()
                }
            }
        }

        /**
         * The static methods of the `@JvmStatic` functions of the companion object, see [withoutCompanionDelegates],
         * told by [declaredMethods].
         */
        fun companionDelegates(): List<DeclaredMethod> {
            declaredMethods()
            return delegates
        }

    }

    /**
     * The [metadataNames], like `com/example/Event`, which the [jvmNames] do not have,
     * mapped to the only one of the [jvmNames] of the same simple name, like `shaded/com/example/Event`,
     * which the [metadataNames] do not have, both named by their JVM internal names,
     * as a class relocated by shading keeps its simple name.
     * A built-in type, or a JDK class, which no class is relocated to, see [isRelocatable], is no such name,
     * like `java/util/List`, which a `kotlin/collections/MutableList` of the metadata is for the JVM, next to `shaded/lib/List`.
     */
    private fun relocatedNames(metadataNames: Set<String>, jvmNames: Set<String>): Map<String, String> {
        val unknownJvmNames = jvmNames.filter { it !in metadataNames && it.isRelocatable }.groupBy { it.substringAfterLast('/') }
        if (unknownJvmNames.isEmpty()) return emptyMap()
        return metadataNames.filter { it !in jvmNames && it.isRelocatable }.mapNotNull { metadataName ->
            unknownJvmNames[metadataName.substringAfterLast('/')]?.singleOrNull()?.let { metadataName to it }
        }.toMap()
    }

    /**
     * The JVM internal names of the direct supertypes of the class of the [name], as reflected, if it can be loaded,
     * or else as its class file, whose [content] is read only then, tells, or `null` if they can be neither reflected nor read.
     */
    private fun jvmSupertypeNames(name: String, content: () -> ClassFileContent?): JvmSupertypes? =
        reflectedSupertypeNames(name)?.let { JvmSupertypes(it) }
            ?: content()?.let {
                JvmSupertypes(it.supertypes.toHashSet(), leftOut = it.malformedSupertypes, isSuperclassLeftOut = it.hasMalformedSuperclass)
            }

    /**
     * The JVM internal names of the direct supertypes of the class of the [name], as reflected, or `null` if it cannot be loaded.
     */
    private fun reflectedSupertypeNames(name: String): Set<String>? =
        loadClassByMetadataName(name)
            ?.let { clazz -> reflectOrNull { (listOfNotNull(clazz.superclass) + clazz.interfaces).mapTo(HashSet()) { it.name.replace('.', '/') } } }

    /**
     * The JVM internal [names] of the direct supertypes of a class, see [jvmSupertypeNames].
     *
     * @param leftOut how many of them a malformed class file leaves out, see [ClassFileContent.malformedSupertypes].
     * @param isSuperclassLeftOut whether the superclass is one of them.
     */
    private inner class JvmSupertypes(
        val names: Set<String>,
        private val leftOut: Int = 0,
        private val isSuperclassLeftOut: Boolean = false
    ) {

        /**
         * Whether each of these supertypes of the [kmClass] is named, by the name of a class, see [isClassInternalName],
         * none of them left out, but the superclass `java/lang/Object` of an interface, see [relocatedFrom].
         */
        fun namesEach(kmClass: KmClass): Boolean = unknownOf(kmClass) == 0 && names.all { isClassInternalName(it) }

        // how many of the supertypes left out might be any class, see relocatedFrom
        private fun unknownOf(kmClass: KmClass): Int {
            val isInterface = kmClass.kind == ClassKind.INTERFACE || kmClass.kind == ClassKind.ANNOTATION_CLASS
            return if (isSuperclassLeftOut && isInterface) leftOut - 1 else leftOut
        }

        /**
         * The names of the supertypes of the [kmClass] which these supertypes are relocated from, see [relocatedNames].
         * The superclass left out of an interface, or of an annotation class, is `java/lang/Object`, as of any of them,
         * of no supertype of the metadata, so that it is not missed, unlike the one of a class, which might be any class.
         * If a supertype is left out, it might be the one of the same simple name which a metadata name is relocated to,
         * rather than the only one left, so that a supertype is paired only when each of these supertypes is of a supertype
         * of the metadata, of its simple name, and the one paired is the only one of its simple name it might be of:
         * - the metadata names no built-in type which these supertypes do not have, but `kotlin/Any`,
         *   as it is another class for the JVM, of another name, like `java/util/List` of `kotlin/collections/MutableList`,
         *   or `kotlin/jvm/functions/FunctionN` of `kotlin/Function23`, maybe a relocated one, when the standard library is shaded,
         *   next to the classes the compiler adds, like `kotlin/jvm/internal/markers/KMappedMarker`,
         * - there are no more of these supertypes, the ones left out too, but the superclass `java/lang/Object`,
         *   than the supertypes of the metadata, unlike with an interface added by the compiler, or by a bytecode tool,
         *   unless the ones named are relocated alike, see [isRelocatedAlike],
         * - the supertype is the only one of its simple name of the supertypes of the metadata which these supertypes do not have,
         *   like `lib/Base` next to `other/Listener`, but not `a/Base` next to `b/Base`,
         * - and every other supertype of its package which these supertypes do not have is paired too,
         *   as the one left out might be relocated to another package, like `lib/Base` to `s1/Base` next to `lib/Listener`
         *   in `s2/Listener`, which tells no relocation of the package when both are there,
         *   while one of a subpackage is looked up with the package, unless another class is found there, see [misplacedSupertypes],
         *   and the supertype is then paired alone, see [relocatedApartFrom].
         */
        fun relocatedFrom(kmClass: KmClass): Map<String, String> = paired(kmClass).first

        /**
         * The names of the supertypes of the [kmClass] which these supertypes are relocated from, see [relocatedFrom],
         * next to another supertype of their package left out, which might be relocated to another package,
         * so that they tell the relocation of their own classes, but not of their packages.
         */
        fun relocatedApartFrom(kmClass: KmClass): Map<String, String> = paired(kmClass).second

        /**
         * Whether each of these supertypes but `java/lang/Object` is either a supertype of the metadata, of the [metadataNames],
         * or [relocated] from one, while at least two of them are relocated, all from one package to another one alike,
         * keeping the names relative to it, like `old/sub/Base` to `renamed/sub/Base` next to `old/Listener` to `renamed/Listener`,
         * so that more of them, with the ones left out, than the supertypes of the metadata, see [relocatedFrom],
         * tell an interface added to the ones named, like by a bytecode tool, taken for one of the ones left out,
         * as an added one would have to be named, by chance, like the supertype the others agree it is relocated to,
         * unlike when only one of them is relocated, which might be an added one of its simple name, like `tool/Base`.
         */
        private fun isRelocatedAlike(relocated: Map<String, String>, metadataNames: List<String>): Boolean {
            if (relocated.size < 2) return false
            val jvmNames = relocated.values.toSet()
            if (names.any { it != OBJECT_INTERNAL_NAME && it !in metadataNames && it !in jvmNames }) return false
            return relocated.map { (metadataName, jvmName) -> relocatedPackageOf(metadataName, jvmName) }.distinct().size == 1
        }

        // the packages a class is relocated from and to, like old to renamed of old/sub/Base and renamed/sub/Base,
        // by the longest path the names end with alike
        private fun relocatedPackageOf(metadataName: String, jvmName: String): Pair<String, String> {
            val metadataPath = metadataName.split('/')
            val jvmPath = jvmName.split('/')
            val length = minOf(metadataPath.size, jvmPath.size)
            var common = 0
            while (common < length && metadataPath[metadataPath.size - 1 - common] == jvmPath[jvmPath.size - 1 - common]) common++
            return metadataPath.dropLast(common).joinToString("/") to jvmPath.dropLast(common).joinToString("/")
        }

        // the supertypes telling the relocation of their packages, and the ones telling only their own, see relocatedFrom
        private fun paired(kmClass: KmClass): Pair<Map<String, String>, Map<String, String>> {
            val relocated = relocatedNames(kmClass.relocatableSupertypes().keys, names)
            val unknown = unknownOf(kmClass)
            if (unknown == 0 || relocated.isEmpty()) return relocated to emptyMap()
            val none = emptyMap<String, String>() to emptyMap<String, String>()
            val metadataNames = kmClass.supertypes.map { (it.classifier as? KmClassifier.Class)?.name ?: return none }
                .filter { it != "kotlin/Any" }
                .map { internalNameOf(it) }
            val unmatched = metadataNames.filter { it !in names }
            if (unmatched.any { !it.isRelocatable }) return none
            if (names.count { it != OBJECT_INTERNAL_NAME } + unknown > metadataNames.size && !isRelocatedAlike(relocated, metadataNames)) {
                return none
            }
            val unmatchedSimpleNames = unmatched.groupingBy { it.substringAfterLast('/') }.eachCount()
            val paired = relocated.filterKeys { unmatchedSimpleNames[it.substringAfterLast('/')] == 1 }
            val unpairedPackages = unmatched.filter { it !in paired }.mapTo(HashSet()) { packageOf(it) }
            return paired.entries.partition { packageOf(it.key) !in unpairedPackages }
                .let { (packaged, apart) -> packaged.associate { it.toPair() } to apart.associate { it.toPair() } }
        }

        /**
         * The supertypes of the [kmClass], by their metadata names, which these supertypes do not have,
         * like the one a malformed class file leaves out, or one of two of the same simple name,
         * and the [dependencies] do not tell, by their JVM internal names, mistaken by the relocation of the [packages],
         * which relocates a package with its subpackages, see [Relocation]: the ones of a subpackage of a relocated package,
         * like `lib/sub/Listener` next to `lib/Base` in `s1/Base`, where a Kotlin class is found, like `s1/sub/Listener`,
         * which its own metadata, not rewritten by a relocation, names by the name it is found by, so that it is declared there,
         * another class, the supertype relocated elsewhere, like to `s2/Listener`, or not at all.
         * A class which these supertypes name, while the metadata does not, is the supertype itself, like of a package renamed,
         * its classes renamed too, not paired by its simple name, like next to an interface of its simple name added by a bytecode tool.
         * A Kotlin class named otherwise is a relocated one, taken for the supertype, also when its metadata names it
         * by yet another name than the class does, like `okio/Sink` found for `lib/internal/okio/Sink`,
         * the copy a library bundles, relocated once more with the library.
         * A Java class found there cannot be told from the relocated one, and is taken for it.
         * The relocation of the class itself, the [own] one, telling where a supertype is looked up, see [Relocation.tells],
         * like `lib/sub/Listener` in `s1/sub/` of `lib/Impl` found as `s1/Impl`, is checked alike, unlike the guess of its prefix.
         *
         * @return the supertypes mapped to the names of the classes declared where they are looked up.
         */
        fun misplacedSupertypes(
            kmClass: KmClass,
            dependencies: Map<String, String>,
            packages: Map<String, String>,
            own: Relocation?
        ): Map<String, String> {
            val relocation = Relocation.ofDependencies(packages, excluded = emptySet())
            if (relocation == null && own == null) return emptyMap()
            val supertypes = kmClass.relocatableSupertypes()
            // a supertype which these supertypes name, but the metadata does not, is relocated there
            fun isRelocatedSupertype(locatedName: String) = internalNameOf(locatedName).let { it in names && it !in supertypes }
            return supertypes
                .filter { (internalName, metadataName) ->
                    internalName !in names && internalName !in dependencies && packageOf(metadataName) !in packages
                }
                .values.mapNotNull { metadataName ->
                    (relocation?.located(metadataName) ?: own?.takeIf { it.tells(metadataName) }?.located(metadataName))
                        ?.takeIf { !isRelocatedSupertype(it) && declaration(it).kotlin?.name == it }
                        ?.let { metadataName to it }
                }
                .toMap()
        }

    }

    /**
     * The names of the supertypes of this class which might be relocated, see [isRelocatable],
     * by their JVM internal names, like `com/example/Outer${'$'}Nested`.
     */
    private fun KmClass.relocatableSupertypes(): Map<String, String> = supertypes
        .mapNotNull { (it.classifier as? KmClassifier.Class)?.name?.takeIf { name -> name.isRelocatable } }
        .associateBy { internalNameOf(it) }

    /**
     * The relocated names, see [relocatedNames], of the direct supertypes of the [supertypeClasses],
     * the Kotlin classes reached through the supertypes of a class, by the names they are found by,
     * as their class files tell them, like `app/shaded/lib/Listener` of `lib/Listener` implemented by `app/Mid`,
     * the classes paired with more than one other not told.
     */
    private fun relocatedSupertypeNames(supertypeClasses: List<Pair<String, KmClass>>): Map<String, String> =
        supertypeClasses.flatMap { (name, kmClass) ->
            val jvmSupertypes = jvmSupertypeNames(name) { readClassBytesByMetadataName(name)?.let { readClass(it) } }
                ?: return@flatMap emptyList()
            jvmSupertypes.relocatedFrom(kmClass).toList()
        }.uniquePairs()

    /**
     * The [names] of the classes the JVM methods of a class tell relocated, see [relocatedSignatureNames],
     * and whether they tell a relocation of some other ones which cannot be paired, like of overloads of the same shape.
     */
    private class SignatureNames(val names: Map<String, String>, val isAmbiguous: Boolean)

    /**
     * The class names of the JVM [signatures] of the metadata, like `com/example/Event` of `on(Lcom/example/Event;)V`,
     * which the [methods] of the class file name otherwise, mapped to these names, like `shaded/com/example/Event`,
     * told method by method: the only signature which the class file does not declare of its shape, see [methodShape],
     * is paired with the only JVM method of this shape which the metadata does not declare,
     * like `on(Lshaded/com/example/Event;)V`, as a class relocated by shading keeps its simple name,
     * so that neither a JVM method of no member, nor one removed by a shrinker, tells a relocation,
     * and neither does a class paired with more than one other,
     * nor a JVM method which the relocation of the class itself, the [own] one, already tells the signature of,
     * like `sh(LEvent;)V` of `sh(Lapp/Event;)V` of a class relocated from `app/` to the root package.
     * A signature and a JVM method of its shape, whose classes are all [isExplained] by the relocation already known,
     * like of the supertypes, are paired first, one to one, so that the other ones of their shape might be paired too,
     * like `on(Lp/lib/sub/Event;)V` and `on(LEvent;)V` next to `on(Lp/lib/Event;)V` and `on(Lp/app/shaded/p/lib/Event;)V`
     * of a supertype relocated from `p/lib/` to `p/app/shaded/p/lib/`.
     */
    private fun relocatedSignatureNames(
        signatures: List<String>,
        methods: List<DeclaredMethod>,
        own: Relocation?,
        isExplained: (metadataName: String, jvmName: String) -> Boolean
    ): SignatureNames {
        val signatureSet = signatures.toHashSet()
        val declaredJvmMethods = methods.filter { !it.isSynthetic }.map { it.name + it.descriptor }
        val jvmMethods =
            if (own == null) declaredJvmMethods else declaredJvmMethods.map { own.unlocatedDescriptor(it).takeIf { it in signatureSet } ?: it }
        val jvmMethodSet = jvmMethods.toHashSet()
        val undeclaredJvmMethods = jvmMethods.filter { it !in signatureSet }
        val undeclaredSignatures = signatures.filter { it !in jvmMethodSet }
        val explainedByRelocation = explainedPairs(undeclaredSignatures, undeclaredJvmMethods, isExplained)
        // the names the JVM methods of the members told so far name their classes by, also the ones which are not relocated,
        // which no other JVM method is paired against, like the one of no member, of a @JvmOverloads function, with a shrunk overload
        // of its shape, naming p/lib/Event as p/ext/Event next to the JVM method of an override naming them both as the metadata does
        val known = KnownNames()
        declaredJvmMethods.forEachIndexed { index, jvmMethod ->
            jvmMethods[index].takeIf { it in signatureSet }?.let { known.add(methodClassNames(it), methodClassNames(jvmMethod)) }
        }
        explainedByRelocation.forEach { (signature, jvmMethod) -> known.add(methodClassNames(signature), methodClassNames(jvmMethod)) }
        // which only the signatures the class file does not declare are paired against
        if (undeclaredSignatures.isNotEmpty()) known.addKotlinClasses(undeclaredJvmMethods)
        // a signature and a JVM method of its shape, whose classes are all known to be named so, like told by the Kotlin classes
        // themselves, are paired like the ones the relocation explains
        val explained = explainedByRelocation + explainedPairs(
            undeclaredSignatures.filter { it !in explainedByRelocation },
            undeclaredJvmMethods.filter { it !in explainedByRelocation.values },
            known::names
        )
        val explainedJvmMethods = explained.values.toHashSet()
        val classNames = HashMap<String, List<String>>()
        fun classNamesOf(method: String) = classNames.getOrPut(method) { methodClassNames(method) }
        fun isContradicted(signature: String, jvmMethod: String) = known.contradicts(classNamesOf(signature), classNamesOf(jvmMethod))
        val unexplainedJvmMethods = undeclaredJvmMethods.filter { it !in explainedJvmMethods }.groupBy { methodShape(it) }
        val unexplainedSignatures = undeclaredSignatures.filter { it !in explained }.groupBy { methodShape(it) }
        // neither a signature whose every JVM method of its shape is contradicted, like a shrunk one, nor such a JVM method, is paired
        val unknownJvmMethods = unexplainedJvmMethods.mapValues { (shape, jvmMethods) ->
            jvmMethods.filter { jvmMethod -> unexplainedSignatures[shape].orEmpty().any { !isContradicted(it, jvmMethod) } }
        }.filterValues { it.isNotEmpty() }
        val explainedNames = explained.flatMap { (signature, jvmMethod) -> relocatedClassNames(methodClassNames(signature), methodClassNames(jvmMethod)) }
        if (unknownJvmMethods.isEmpty()) return SignatureNames(explainedNames.uniquePairs(), isAmbiguous = false)
        // paired one to one, as a JVM method of the same shape as more than one signature might be the one of any of them,
        // like of an overload next to a shrunk one
        val unknownSignatures = unexplainedSignatures.mapValues { (shape, signatures) ->
            signatures.filter { signature -> unknownJvmMethods[shape].orEmpty().any { !isContradicted(signature, it) } }
        }.filterValues { it.isNotEmpty() }
        val pairs = unknownSignatures.values.mapNotNull { it.singleOrNull() }.flatMap { signature ->
            val jvmMethod = unknownJvmMethods[methodShape(signature)]?.singleOrNull() ?: return@flatMap emptyList()
            relocatedClassNames(methodClassNames(signature), methodClassNames(jvmMethod))
        } + explainedNames
        val ambiguous = unknownSignatures.filter { (shape, signatures) ->
            unknownJvmMethods[shape]?.let { jvmMethods -> signatures.size > 1 || jvmMethods.size > 1 } == true
        }
        val overloads = ambiguous.mapValues { (shape, signatures) -> signatures to unknownJvmMethods.getValue(shape) }
        val prefixPaired = prefixRelocatedPairs(overloads, isExplained, ::isContradicted)
        // the only signature, and the only JVM method, of a shape left unpaired by the package prefix, are paired one to one,
        // like the only ones of their shape above, like on(Llib/sub/Event;)V and on(Lshaded/lib/sub/Event;)V next to the overloads taking lib/Event,
        // relocated to the root package, while lib/sub/ is relocated to shaded/lib/sub/
        val prefixPairedJvmMethods = prefixPaired.values.mapTo(HashSet()) { it.jvmMethod }
        val leftPaired = overloads.values.mapNotNull { (signatures, jvmMethods) ->
            val signature = signatures.filter { it !in prefixPaired }.singleOrNull() ?: return@mapNotNull null
            val jvmMethod = jvmMethods.filter { it !in prefixPairedJvmMethods }.singleOrNull()
                ?.takeUnless { isContradicted(signature, it) } ?: return@mapNotNull null
            signature to relocatedClassNames(methodClassNames(signature), methodClassNames(jvmMethod))
        }.toMap()
        // a class told by a JVM method of its own shape is not told otherwise by the package prefix
        val told = pairs.mapTo(HashSet()) { it.first }
        val prefixPairs = (prefixPaired.values.flatMap { it.names } + leftPaired.values.flatten()).filter { it.first !in told }
        // the class files of the supertypes are read only for the signatures which are paired by neither
        val isAmbiguous = ambiguous.values.any { signatures -> signatures.any { it !in prefixPaired && it !in leftPaired } }
        return SignatureNames((pairs + prefixPairs).uniquePairs(), isAmbiguous)
    }

    /**
     * The names the JVM methods of a class name the classes of the JVM signatures of its metadata by, as told so far,
     * see [relocatedSignatureNames], each class named by one name, and each name naming one class,
     * as a relocation renames a class, like by shading, to one name, of no other class.
     */
    private class KnownNames {

        private val jvmNames = HashMap<String, String>()

        private val metadataNames = HashMap<String, String>()

        /**
         * Adds the [jvmClassNames] of a JVM method naming the [classNames] of a JVM signature of the metadata, see [methodClassNames].
         */
        fun add(classNames: List<String>, jvmClassNames: List<String>) = classNames.zip(jvmClassNames).forEach { (metadataName, jvmName) ->
            jvmNames.putIfAbsent(metadataName, jvmName)
            metadataNames.putIfAbsent(jvmName, metadataName)
        }

        /**
         * Whether the class of the [metadataName] is known to be named by the [jvmName].
         */
        fun names(metadataName: String, jvmName: String): Boolean = jvmNames[metadataName] == jvmName

        /**
         * Whether a JVM method of the [jvmClassNames] would name a class of the [classNames] of a JVM signature of the metadata
         * by another name than known, or another class by a known name.
         */
        fun contradicts(classNames: List<String>, jvmClassNames: List<String>): Boolean =
            classNames.zip(jvmClassNames).any { (metadataName, jvmName) ->
                jvmNames[metadataName].let { it != null && it != jvmName } || metadataNames[jvmName].let { it != null && it != metadataName }
            }

    }

    /**
     * Adds the names the [jvmMethods] name the Kotlin classes by,
     * each told by the Kotlin class found by the JVM name itself, whose own metadata, which a relocation does not rewrite,
     * names it as a JVM signature of the metadata does, like `p/lib/Event` of the class found by `p/app/shaded/p/lib/Event`,
     * or by `p/lib/Event`, when it is not relocated; no name is taken for the one of a class otherwise,
     * like for the one a relocation known would give it, as another class might be relocated to that very name,
     * like `p/ext/Event` to `p/app/shaded/p/lib/sub/Event`, next to `p/lib/` relocated to `p/app/shaded/p/lib/`,
     * and neither is the name of a Java class, or of a class which is not found, which tell nothing.
     *
     * @param signatures the JVM signatures of the metadata whose classes are told only, or `null` to tell also a Kotlin class
     *   which none of them names, like `p/lib/sub/Event` of a `@JvmStatic` function of the companion object, a JVM method of the class,
     *   which is then not the relocated `p/lib/Event` of a signature either.
     */
    private fun KnownNames.addKotlinClasses(jvmMethods: Collection<String>, signatures: Collection<String>? = null) {
        if (jvmMethods.isEmpty()) return
        val metadataClassNames = signatures?.flatMapTo(HashSet()) { methodClassNames(it) }
        jvmMethods.flatMapTo(HashSet()) { methodClassNames(it) }.forEach { jvmName ->
            val metadataName = kotlinNameOf(jvmName)?.let { internalNameOf(it) } ?: return@forEach
            if (metadataClassNames == null || metadataName in metadataClassNames) add(listOf(metadataName), listOf(jvmName))
        }
    }

    /**
     * The [signatures] paired with the [jvmMethods] of their shapes, see [methodShape], whose classes are all [isExplained],
     * each with the only one, see [relocatedSignatureNames].
     */
    private fun explainedPairs(
        signatures: List<String>,
        jvmMethods: List<String>,
        isExplained: (metadataName: String, jvmName: String) -> Boolean
    ): Map<String, String> {
        val jvmMethodsByShape = jvmMethods.groupBy { methodShape(it) }
        val pairs = signatures.flatMap { signature ->
            val classNames = methodClassNames(signature)
            jvmMethodsByShape[methodShape(signature)].orEmpty().filter { jvmMethod ->
                val names = relocatedClassNames(classNames, methodClassNames(jvmMethod))
                names.isNotEmpty() && names.all { (metadataName, jvmName) -> isExplained(metadataName, jvmName) }
            }.map { signature to it }
        }
        val bySignature = pairs.groupingBy { it.first }.eachCount()
        val byJvmMethod = pairs.groupingBy { it.second }.eachCount()
        return pairs.filter { bySignature.getValue(it.first) == 1 && byJvmMethod.getValue(it.second) == 1 }.toMap()
    }

    /**
     * The [classNames] of a JVM signature of the metadata, see [methodClassNames],
     * which the [jvmClassNames] of a JVM method name otherwise, mapped to these names.
     */
    private fun relocatedClassNames(classNames: List<String>, jvmClassNames: List<String>): List<Pair<String, String>> =
        classNames.zip(jvmClassNames).filter { (metadataName, jvmName) -> metadataName != jvmName && metadataName.isRelocatable }

    /**
     * A JVM [signature] of the metadata paired with the [jvmMethod] of its shape, naming its relocated class [names] otherwise,
     * see [prefixRelocatedPairs].
     */
    private class PrefixPaired(val signature: String, val jvmMethod: String, val names: List<Pair<String, String>>)

    /**
     * The JVM signatures of the metadata paired with the JVM methods of the same shape, see [PrefixPaired],
     * of the [overloads], the signatures and the JVM methods by their shapes, which cannot be paired one to one,
     * paired by the relocation of a package prefix, see [prefixRelocation], telling more of the signatures than any other one,
     * at least two, like `lib/` to the root package, telling `on(Llib/Event;)V` as `on(LEvent;)V`
     * and `on(Llib/sub/Event;)V` as `on(Lsub/Event;)V`, unlike `lib/` to `sub/`, or `lib/sub/` to the root package,
     * each telling one of them, a signature, and a JVM method, paired by the prefix with more than one other not told,
     * by the signature.
     * The classes which the relocation already known [isExplained], like the one of the class itself, are not told by the prefix,
     * like `shaded/app/Event` of `app/Event` of a class relocated from `app/` to `shaded/app/`,
     * telling `on(Lapp/Event;Llib/Event;)V` as `on(Lshaded/app/Event;LEvent;)V` by `lib/` to the root package,
     * and neither are the classes which the signatures of a shape all name alike, and their JVM methods do too,
     * named so whichever JVM method is the one of a signature, like `ext/Event` named `shaded/ext/Event` by them all,
     * unless they are the only ones a JVM method names otherwise,
     * and a signature is not paired with a JVM method when [isContradicted], see [KnownNames].
     */
    private fun prefixRelocatedPairs(
        overloads: Map<String, Pair<List<String>, List<String>>>,
        isExplained: (metadataName: String, jvmName: String) -> Boolean,
        isContradicted: (signature: String, jvmMethod: String) -> Boolean
    ): Map<String, PrefixPaired> {
        // the class names of each method parsed once, as each signature is compared with each JVM method of its shape
        val classNames = HashMap<String, List<String>>()
        fun classNamesOf(method: String) = classNames.getOrPut(method) { methodClassNames(method) }
        // each pair of a signature and a JVM method of its shape, whose classes differ by the same prefix relocation,
        // with the relocated class names
        val explained = overloads.values.flatMap { (signatures, jvmMethods) ->
            // the classes every signature of the shape names alike, and every JVM method does too, at the same position
            val alike = classNamesOf(signatures.first()).indices.filterTo(HashSet()) { index ->
                signatures.all { classNamesOf(it)[index] == classNamesOf(signatures.first())[index] } &&
                    jvmMethods.all { classNamesOf(it)[index] == classNamesOf(jvmMethods.first())[index] }
            }
            signatures.flatMap { signature ->
                jvmMethods.filter { !isContradicted(signature, it) }.mapNotNull { jvmMethod ->
                    val names = relocatedClassNames(classNamesOf(signature), classNamesOf(jvmMethod))
                    val unexplained = names.filter { (metadataName, jvmName) -> !isExplained(metadataName, jvmName) }
                    val told = classNamesOf(signature).zip(classNamesOf(jvmMethod)).filterIndexed { index, name -> index !in alike && name in unexplained }
                    told.ifEmpty { unexplained }
                        .map { (metadataName, jvmName) -> prefixRelocation(metadataName, jvmName) }.distinct().singleOrNull()
                        ?.let { prefix -> prefix to PrefixPaired(signature, jvmMethod, names) }
                }
            }
        }.groupBy({ it.first }, { it.second })
        if (explained.isEmpty()) return emptyMap()
        val support = explained.mapValues { (_, pairs) -> pairs.distinctBy { it.signature }.size }
        val most = support.values.max()
        if (most < 2 || support.values.count { it == most } > 1) return emptyMap()
        val pairs = explained.getValue(support.entries.first { it.value == most }.key)
        val bySignature = pairs.groupingBy { it.signature }.eachCount()
        val byJvmMethod = pairs.groupingBy { it.jvmMethod }.eachCount()
        return pairs.filter { bySignature.getValue(it.signature) == 1 && byJvmMethod.getValue(it.jvmMethod) == 1 }
            .associateBy { it.signature }
    }

    /**
     * The relocation of a package prefix naming the class of the [metadataName] by the [jvmName], from and to,
     * like `lib/` to the root package, `""`, of `lib/sub/Event` named `sub/Event`, the trailing packages they share kept,
     * both of the same simple name, as their methods are of the same shape, see [methodShape].
     */
    private fun prefixRelocation(metadataName: String, jvmName: String): Pair<String, String> {
        val metadataSegments = metadataName.split('/')
        val jvmSegments = jvmName.split('/')
        var shared = 1
        while (shared < metadataSegments.size && shared < jvmSegments.size &&
            metadataSegments[metadataSegments.size - 1 - shared] == jvmSegments[jvmSegments.size - 1 - shared]
        ) shared++
        return metadataSegments.dropLast(shared).joinToString("") { "$it/" } to jvmSegments.dropLast(shared).joinToString("") { "$it/" }
    }

    /**
     * The JVM signatures of the members of this class, as its metadata tells, like `on(Lcom/example/Event;)V`.
     */
    private fun KmClass.jvmSignatures(): List<String> =
        functions.mapNotNull { it.signature?.toString() } +
            properties.flatMap { listOfNotNull(it.getterSignature?.toString(), it.setterSignature?.toString()) } +
            constructors.mapNotNull { it.signature?.toString() }

    /**
     * The JVM methods the `@JvmOverloads` functions and constructors of this class would declare next to their JVM signatures,
     * which the metadata does not tell, each dropping one more of the value parameters declaring a default value, from the last one,
     * wherever they are, like `other(Lp/lib/Event;)V` of `other(Lp/lib/Event;I)V` of `fun other(e: Event, n: Int = 0)`;
     * a malformed descriptor tells none.
     * The metadata does not tell the `@JvmOverloads` annotation, so every function, or constructor, declaring a default value
     * is assumed to be annotated: this only accepts the JVM methods of these names and descriptors where the class file declares them,
     * see `isExplaining` of [relocation], as the ones of members, which a compiler declares only for an annotated function,
     * while a JVM method of such a shape which a bytecode tool adds, of no member, is taken for an overload, a shape left out.
     * A suspend function keeps its trailing `Continuation` parameter,
     * like `su(Lp/lib/Event;Lkotlin/coroutines/Continuation;)Ljava/lang/Object;`,
     * and one whose JVM name is mangled for a value class parameter, like `ov-Qn1smSk` of `fun ov(e: Event, n: UInt = 0u)`,
     * has overloads named by the hash of the parameters left, which the compiler computes, see [JvmOverloads.contains],
     * like `ov(Lp/lib/Event;)V`, not mangled, as it takes no value class,
     * followed by the module name of an internal function, like `ov${'$'}app(Lp/lib/Event;)V` of `ov-Qn1smSk${'$'}app` of the module `app`.
     */
    private fun KmClass.jvmOverloads(): JvmOverloads {
        val overloads = HashSet<String>()
        val mangledOverloads = HashSet<MangledOverload>()
        fun add(signature: JvmMethodSignature?, defaults: List<Boolean>, isSuspend: Boolean, name: String?) {
            if (signature == null || true !in defaults) return
            val arguments = argumentTypes(signature.descriptor)?.toMutableList() ?: return
            // the value parameters are the last arguments, after the outer instance, or the receivers, but for a Continuation
            val continuation = if (isSuspend) 1 else 0
            val offset = arguments.size - continuation - defaults.size
            if (offset < 0) return
            val returnType = signature.descriptor.substringAfterLast(')')
            // the mangled JVM name of a function taking a value class, like ov-Qn1smSk, keeps the name of the function before the hash,
            // and the module name of an internal one after it, like ov-Qn1smSk${'$'}app, as the hash has no ${'$'}
            val isMangled = name != null && signature.name.startsWith("$name-")
            val moduleSuffix = if (!isMangled) "" else signature.name.removePrefix("$name-").let { hashed ->
                hashed.indexOf('$').let { if (it < 0) "" else hashed.substring(it) }
            }
            defaults.indices.reversed().filter { defaults[it] }.forEach { index ->
                arguments.removeAt(offset + index)
                val descriptor = arguments.joinToString("", "(", ")") { it.descriptor } + returnType
                if (isMangled) mangledOverloads += MangledOverload(name, moduleSuffix, descriptor) else overloads += signature.name + descriptor
            }
        }
        functions.forEach { function ->
            add(function.signature, function.valueParameters.map { it.declaresDefaultValue }, function.isSuspend, function.name)
        }
        constructors.forEach { constructor ->
            add(constructor.signature, constructor.valueParameters.map { it.declaresDefaultValue }, isSuspend = false, name = null)
        }
        return JvmOverloads(overloads, mangledOverloads)
    }

    /**
     * An overload of a function whose JVM name is mangled, see [jvmOverloads], by the [name] of the function,
     * the [moduleSuffix] of an internal one, like `${'$'}app`, or else empty, and its [descriptor].
     */
    private data class MangledOverload(val name: String, val moduleSuffix: String, val descriptor: String)

    /**
     * The JVM methods of the `@JvmOverloads` functions and constructors of a class, see [jvmOverloads],
     * by their JVM names and descriptors, and the [mangledOverloads] of the functions whose JVM names are mangled.
     */
    private class JvmOverloads(private val overloads: Set<String>, private val mangledOverloads: Set<MangledOverload>) {

        /**
         * Whether the [jvmMethod], like `ov(Lp/lib/Event;)V`, is one of the overloads,
         * one of a mangled function named either by its name, or by its name followed by any hash, like `ov-OsBMiQA`,
         * as the hash of the value class parameters left is not computed here, and then by the module name of an internal one,
         * like `ov-Qn1smSk${'$'}app`.
         */
        operator fun contains(jvmMethod: String?): Boolean {
            if (jvmMethod == null) return false
            if (jvmMethod in overloads) return true
            if (mangledOverloads.isEmpty()) return false
            val descriptorStart = jvmMethod.indexOf('(')
            if (descriptorStart < 0) return false
            val jvmName = jvmMethod.substring(0, descriptorStart)
            val descriptor = jvmMethod.substring(descriptorStart)
            return mangledOverloads.any { overload ->
                overload.descriptor == descriptor && jvmName.endsWith(overload.moduleSuffix) &&
                    jvmName.removeSuffix(overload.moduleSuffix).let { unsuffixed ->
                        unsuffixed == overload.name ||
                            (unsuffixed.startsWith(overload.name + "-") && '$' !in unsuffixed.removePrefix(overload.name + "-"))
                    }
            }
        }

    }

    /**
     * The declaration of the class of the [metadataName], which a class, or one of its supertypes, refers to,
     * found by its located name, see [Relocation.located], by the [relocation] of the class, see [relocation],
     * like an outer class, or a supertype, relocated with the class, or a relocated dependency of the class,
     * or else by the [metadataName], like a class of another package, or one excluded from the relocation.
     */
    private fun declaration(relocation: Relocation?, metadataName: String): Declaration =
        foundDeclaration(relocation, metadataName).second

    /**
     * The [declaration] of the class of the [metadataName], with the name it is found by, or else looked up by last.
     */
    private fun foundDeclaration(relocation: Relocation?, metadataName: String): Pair<String, Declaration> {
        val located = located(relocation, metadataName) ?: return declarationOrInRootPackage(relocation, metadataName)
        val failureCount = transientFailures.count()
        val declaration = declaration(located)
        // not taken for one excluded from the relocation when it cannot be told, maybe only for now
        if (declaration.isFound || transientFailures.count() != failureCount) return located to declaration
        return declarationOrInRootPackage(relocation, metadataName)
    }

    /**
     * The declaration of the class of the [metadataName], or else of the one of the root package, which it might be
     * relocated to with the other classes of its package, see [Relocation.locatedInRootPackage],
     * with the name it is found by, or else looked up by last.
     */
    private fun declarationOrInRootPackage(relocation: Relocation?, metadataName: String): Pair<String, Declaration> {
        val failureCount = transientFailures.count()
        val declaration = declaration(metadataName)
        if (declaration.isFound || transientFailures.count() != failureCount) return metadataName to declaration
        return rootLocated(relocation, metadataName)?.let { it to declaration(it) } ?: (metadataName to declaration)
    }

    /**
     * This Java supertype, named by its JVM name, which the [relocation] might have relocated,
     * named by the name the Kotlin metadata would refer to it by, see [Relocation.unlocated],
     * which is safe, as it is looked up by its located name first, see [declaration],
     * with its type arguments named by the metadata names of the Kotlin classes found by their JVM names, see [metadataNamed],
     * as they are substituted for the type parameters of a Kotlin supertype, matched against the types of the metadata.
     */
    private fun ClassType.unlocated(relocation: Relocation?): ClassType = if (relocation == null) this else copy(
        name = relocation.unlocated(name),
        arguments = arguments.map { it.copy(type = it.type.metadataNamed(relocation)) },
        outer = outer?.metadataNamed(relocation) as ClassType?
    )

    /**
     * This type, named by its JVM name, which might be relocated, named by the metadata name of the Kotlin class found there,
     * which the Kotlin metadata refers to it by, or else as it is, like a Java class, as no name is guessed,
     * since a type of a package starting like the relocation prefix might not be relocated,
     * but matched also by the name the metadata would refer to it by, see [ClassType.unlocatedName].
     */
    private fun MemberType.metadataNamed(relocation: Relocation): MemberType = when (this) {
        is ClassType -> {
            val metadataName = declaration(name).kotlin?.name
            copy(
                name = metadataName ?: name,
                arguments = arguments.map { it.copy(type = it.type.metadataNamed(relocation)) },
                outer = outer?.metadataNamed(relocation) as ClassType?,
                unlocatedName = if (metadataName != null) null else relocation.unlocated(name).takeIf { it != name }
            )
        }
        else -> this
    }

    /**
     * This type, named by its JVM name, which might be relocated, matched also by the name the Kotlin metadata
     * would refer to it by, see [ClassType.unlocatedName], or to its erasure, see [TypeParameterType.unlocatedErasure],
     * or else might refer to it by, see [Relocation.guessedUnlocated].
     */
    private fun MemberType.unlocatedType(relocation: Relocation): MemberType = when (this) {
        is ClassType -> copy(
            arguments = arguments.map { it.copy(type = it.type.unlocatedType(relocation)) },
            outer = outer?.unlocatedType(relocation) as ClassType?,
            unlocatedName = relocation.unlocated(name).takeIf { it != name } ?: relocation.guessedUnlocated(name) ?: unlocatedName
        )
        // a type variable of a Java method is erased to its bound, which might be relocated
        is TypeParameterType -> copy(
            unlocatedErasure = erasure?.let { relocation.unlocated(it).takeIf { name -> name != it } ?: relocation.guessedUnlocated(it) }
        )
        UnknownType -> this
    }

    /**
     * This Java member, with each of its types, named by its JVM name, matched also by the name the Kotlin metadata
     * would refer to it by, see [unlocatedType], as a type of a package starting like the relocation prefix might not be relocated,
     * like `com/google/gson/JsonElement` of a class relocated to `com/acme/probe` from `acme/probe`,
     * while another type of the same member is.
     */
    private fun Overridable.withUnlocated(relocation: Relocation?): Overridable {
        if (relocation == null) return this
        return Overridable(
            contexts = contexts.map { it.unlocatedType(relocation) },
            receiver = receiver?.unlocatedType(relocation),
            parameters = parameters.map { it.unlocatedType(relocation) },
            typeParameterCount = typeParameterCount,
            isJava = isJava,
            isPlatform = isPlatform,
            visibility = visibility,
            declaresDefaultValues = declaresDefaultValues,
            key = key,
            javaKey = javaKey,
            primitives = primitives,
            typeParameterBounds = typeParameterBounds?.map { bounds -> bounds.map { it.unlocatedType(relocation) } },
            boundNullabilities = boundNullabilities,
            platformBounds = platformBounds
        )
    }

    private fun findDeclaration(name: String): Declaration {
        val builtinClass = builtinClasses()[name]
        // a built-in type without its own class file, like List, is not looked up through the class loader,
        // which would only throw a ClassNotFoundException, unless the class loader serves no class files
        // of the standard library, so that the ones it has cannot be told
        if (builtinClass == null || !servesStdlibClassFiles || classLoader.hasClassFile(binaryNameOf(name))) {
            // the built-in declaration of a type having its own class file, like KClass, is incomplete
            loadKmClassByMetadataName(name)?.let { return Declaration(it, null) }
        }
        builtinClass?.let { kmClass ->
            // members of Any are fully described by its Kotlin declaration, unlike the JVM members of Object
            val builtinJavaClass = if (name == "kotlin/Any") null else builtinJavaClasses[name]
            val hiddenJavaMethods = when {
                !name.startsWith("kotlin/collections/") -> emptySet()
                name.substringAfterLast('/').contains("Mutable") -> hiddenCollectionMethods
                else -> hiddenCollectionMethods + mutatingCollectionMethods
            }
            return Declaration(kmClass, builtinJavaClass, hiddenJavaMethods)
        }
        loadClassByMetadataName(name)?.let { return Declaration(null, it) }
        return Declaration(null, null, javaClassFile = unloadableClassBytesByMetadataName(name)?.let { readJavaClassFile(it, name) })
    }

    /**
     * Reads the class file of a Java class of the Kotlin class [name], which cannot be loaded, see [readClass],
     * also when it cannot be parsed, like when it is too new for ASM,
     * or returns `null` if it cannot be read, or it is of another class, like one of a name differing only in case,
     * or it is a Kotlin class, whose metadata cannot be read, as its JVM methods are not its Kotlin members,
     * or a supertype of it is malformed, and left out, whose members the class would then miss,
     * or named like an array type, like `[Lcom/example/Foo;`, or of an empty name, by a valid `Class` entry,
     * which is no class to inherit the members of.
     */
    private fun readJavaClassFile(bytes: ByteArray, name: String): JavaClassFile? {
        val content = readClass(bytes)
            ?.takeIf { !it.isKotlin && !it.hasMalformedSupertype && it.supertypes.all { supertype -> isClassInternalName(supertype) } }
            ?: return null
        val internalName = content.name?.takeIf { it == binaryNameOf(name).replace('.', '/') } ?: return null
        return JavaClassFile(internalName, content.methods, content.signature, content.superName, content.interfaces)
    }

    /**
     * The type arguments substituted for the type variables of a Java class, and of its outer classes if it is an inner class,
     * bound per declaring class, from the innermost one.
     *
     * @param scopes the declaring classes with the type arguments of their type variables, by their names,
     *   where the class is `null` for a class known only from its class file, see [classFileSubstitution].
     */
    private class JavaSubstitution(private val scopes: List<Pair<Class<*>?, Map<String, Lazy<MemberType>>>>) {

        /**
         * The type argument of a reflected type variable of a class, or `null` if it is not declared by one of the scopes.
         */
        operator fun get(typeVariable: TypeVariable<*>): MemberType? =
            scopes.firstOrNull { (declaration, _) -> declaration != null && declaration == typeVariable.genericDeclaration }
                ?.second?.get(typeVariable.name)?.value

        /**
         * The type argument of a type variable of a class known only by its [name], like in a generic signature,
         * declared by the innermost scope declaring this name, as it shadows the outer ones.
         */
        operator fun get(name: String): MemberType? =
            scopes.firstNotNullOfOrNull { (_, typeArguments) -> typeArguments[name] }?.value

    }

    /**
     * The type variables of the [javaClass], and of its outer classes if it is an inner class,
     * mapped to the type arguments of the [supertype], and of its outer types,
     * or to the erasures of their bounds if the [supertype] is raw, reflected only when a member refers to them.
     */
    private fun javaSubstitution(javaClass: Class<*>, supertype: ClassType): JavaSubstitution {
        val scopes = mutableListOf<Pair<Class<*>?, Map<String, Lazy<MemberType>>>>()
        var declaration: Class<*>? = javaClass
        var type: ClassType? = supertype
        // the outer type of a raw inner type is raw as well
        val isRaw = supertype.isRaw
        while (declaration != null) {
            val typeArguments = type?.arguments
            // a malformed generic signature
            val typeParameters = reflectOrNull { declaration.typeParameters } ?: break
            scopes += declaration to typeParameters.withIndex().associate { (index, typeVariable) ->
                typeVariable.name to if (isRaw) {
                    lazy(LazyThreadSafetyMode.NONE) { boundErasure(typeVariable) }
                } else {
                    lazyOf(typeArguments?.getOrNull(index)?.type ?: UnknownType)
                }
            }
            // a static nested class cannot refer to the type variables of its outer class
            if (Modifier.isStatic(declaration.modifiers)) break
            declaration = reflectOrNull { declaration.declaringClass }
            type = type?.outer
        }
        return JavaSubstitution(scopes)
    }

    /**
     * The type a [typeVariable] of a raw type is erased to: the erasure of its first bound,
     * or an unknown type if the bound refers to a class missing from the classpath.
     */
    private fun boundErasure(typeVariable: TypeVariable<*>): MemberType = reflectOrNull {
        var bound: JavaType? = typeVariable
        // javac rejects cyclic bounds, but a malformed class file might declare them, which reflection does not check
        val visited = mutableSetOf<TypeVariable<*>>()
        while (bound is TypeVariable<*> && visited.add(bound)) {
            bound = bound.bounds.firstOrNull()
        }
        when (bound) {
            is Class<*> -> javaClassType(bound)
            is ParameterizedType -> javaClassType(bound.rawType as Class<*>)
            else -> UnknownType
        }
    } ?: UnknownType

    /**
     * Runs a reflective [block], returning `null` if it throws because a reflected type refers to a class
     * missing from the classpath, or a generic signature is malformed, as the generic types are resolved lazily.
     */
    private inline fun <T : Any> reflectOrNull(block: () -> T?): T? = try {
        block()
    } catch (_: TypeNotPresentException) {
        null
    } catch (_: MalformedParameterizedTypeException) {
        null
    } catch (_: LinkageError) {
        null
    }

    /**
     * The overridable methods of a Java class, by their names.
     */
    private fun javaMethods(
        javaClass: Class<*>,
        ownerPackage: String,
        substitution: JavaSubstitution
    ): List<Pair<String, Overridable>> {
        // a method signature might refer to a class missing from the classpath
        val methods = reflectOrNull { javaClass.declaredMethods }
            ?: return asmMethods(javaClass, ownerPackage, substitution)
        val overridables = methods
            .filter { method ->
                val modifiers = method.modifiers
                !method.isSynthetic && !method.isBridge &&
                    !Modifier.isStatic(modifiers) && !Modifier.isFinal(modifiers) && !Modifier.isPrivate(modifiers) &&
                    (Modifier.isPublic(modifiers) || Modifier.isProtected(modifiers) ||
                        javaClass.packageName == ownerPackage)
            }
        // a generic type, like a wildcard or a type variable bound, might refer to a class missing from the classpath
        return reflectOrNull { overridables.map { method -> method.name to javaOverridable(javaClass, method, substitution) } }
            ?: asmMethods(javaClass, ownerPackage, substitution)
    }

    /**
     * The generic types are resolved lazily, so this might throw when they refer to a class missing from the classpath.
     */
    private fun javaOverridable(javaClass: Class<*>, method: Method, substitution: JavaSubstitution): Overridable {
        val bounds = javaBounds(method)
        fun JavaType.isClassTypeVariable() = this is TypeVariable<*> && genericDeclaration is Class<*>
        fun annotated(index: Int, boundIndex: Int) = bounds.annotated.getOrNull(index)?.getOrNull(boundIndex)
        return Overridable(
            receiver = null,
            // a type variable of the method, or an array of it, of the nullability it tells, see functionTypeParametersMatch
            parameters = method.genericParameterTypes.mapIndexed { position, parameterType ->
                val type = javaType(parameterType, substitution, method)
                when {
                    type.isOfFunctionTypeParameter() -> type.withNullability(javaTypeVariableParameterNullability(method, position))
                    // a type variable of the class annotated not null is of the type given, not nullable, see isNullableGivenByKotlin,
                    // like the String of the @NonNull E of a Base<String?>
                    parameterType is TypeVariable<*> && parameterType.genericDeclaration is Class<*> &&
                        javaParameterAnnotatedNullability(method, position) == false -> type.withTopNullability(false)
                    else -> type
                }
            },
            typeParameterCount = method.typeParameters.size,
            isJava = true,
            isPlatform = javaClass.isPlatformClass,
            javaKey = javaMemberKey(javaClass.name, method.name, AsmType.getMethodDescriptor(method)),
            // platform types, also the type variables nested in them, unless the class is marked,
            // but a type variable of the class, of the type argument given for it, see platformBounds, or as annotated,
            // and the types nested in them as annotated
            typeParameterBounds = method.typeParameters.mapIndexed { index, typeVariable ->
                typeVariable.bounds.mapIndexed { boundIndex, bound ->
                    val isAnnotatedNullable = annotated(index, boundIndex)
                    val type = if (bound.isClassTypeVariable()) {
                        javaType(bound, substitution, method).let { given ->
                            if (isAnnotatedNullable == null) given else given.withTopNullability(isAnnotatedNullable)
                        }
                    } else {
                        javaType(bound, substitution, method, isPlatform = !bounds.isMarked)
                    }
                    bounds.nested.getOrNull(index)?.getOrNull(boundIndex).orEmpty().entries.fold(type) { nested, (path, isNullable) ->
                        nested.withNullabilityAt(path, isNullable)
                    }
                }
            },
            // which an override declares so, when the method tells them, by an annotation, or by the mark of its class
            boundNullabilities = method.typeParameters.mapIndexed { index, typeVariable ->
                typeVariable.bounds.mapIndexed { boundIndex, bound ->
                    if (bound.isClassTypeVariable()) null else annotated(index, boundIndex) ?: false.takeIf { bounds.isMarked }
                }
            },
            platformBounds = method.typeParameters.flatMapIndexedTo(HashSet()) { index, typeVariable ->
                typeVariable.bounds.indices.filter {
                    typeVariable.bounds[it].isClassTypeVariable() && annotated(index, it) == null && !bounds.isMarked
                }.map { index to it }
            }
        )
    }

    // whether this is a type parameter of a function, or an array of it, also of arrays
    private fun MemberType.isOfFunctionTypeParameter(): Boolean = when (this) {
        is TypeParameterType -> isOfFunction
        is ClassType -> name == "kotlin/Array" && arguments.singleOrNull()?.type?.isOfFunctionTypeParameter() == true
        UnknownType -> false
    }

    // this type parameter of a function, or the array of it, and its elements, of the nullability, null of a platform type
    private fun MemberType.withNullability(isNullable: Boolean?): MemberType = when (this) {
        is TypeParameterType -> copy(nullable = isNullable)
        is ClassType -> copy(nullable = isNullable, arguments = arguments.map { TypeArgument(it.variance, it.type.withNullability(isNullable)) })
        UnknownType -> this
    }

    // this type of the nullability an annotation tells, a platform type still of either mutability, see ClassType.isJavaAnnotated
    private fun MemberType.withTopNullability(isNullable: Boolean): MemberType = when (this) {
        // a Kotlin type parameter of nullable bounds given for a type variable annotated not null is definitely not nullable
        is TypeParameterType -> copy(nullable = isNullable, isDefinitelyNonNull = !isNullable && (isDefinitelyNonNull || isNullableBounded))
        is ClassType -> copy(nullable = isNullable, isJavaAnnotated = isJavaAnnotated || isFlexible)
        UnknownType -> this
    }

    /**
     * This type with the type nested in it at the type [path] of the class file, like `0;` of a type argument,
     * or `[` of an array element, of the nullability its annotation tells, see [JavaBounds.nested].
     */
    private fun MemberType.withNullabilityAt(path: String, isNullable: Boolean): MemberType {
        if (path.isEmpty()) return withTopNullability(isNullable)
        if (this !is ClassType) return this
        val index: Int
        val rest: String
        if (path.startsWith("[")) {
            index = 0
            rest = path.substring(1)
        } else {
            val end = path.indexOf(';')
            index = path.substring(0, end.coerceAtLeast(0)).toIntOrNull() ?: return this
            rest = path.substring(end + 1)
        }
        if (index !in arguments.indices) return this
        return copy(
            arguments = arguments.mapIndexed { position, argument ->
                if (position == index) TypeArgument(argument.variance, argument.type.withNullabilityAt(rest, isNullable)) else argument
            }
        )
    }

    private fun javaSupertypes(javaClass: Class<*>, substitution: JavaSubstitution): List<ClassType> {
        val rawSupertypes = listOfNotNull(javaClass.superclass) + javaClass.interfaces
        val supertypes = reflectOrNull {
            (listOfNotNull(javaClass.genericSuperclass) + javaClass.genericInterfaces).map { type ->
                // a generic supertype given as a class is raw
                if (type is Class<*>) {
                    javaClassType(type).copy(isRaw = true)
                } else {
                    javaType(type, substitution, method = null)
                }
            }
        } ?: rawSupertypes.map { javaClassType(it) }
        val classTypes = supertypes.filterIsInstance<ClassType>()
        // the type arguments a Java class gives are platform types, like the E! of MutableList<E!> of java.util.Vector<E>,
        // also when a Kotlin class gives them in turn, unlike the ones of a pure implementation, see PURE_IMPLEMENTATIONS
        if (AsmType.getInternalName(javaClass) in PURE_IMPLEMENTATIONS) return classTypes
        return classTypes.map { type -> type.copy(arguments = type.arguments.map { TypeArgument(it.variance, it.type.flexible()) }) }
    }

    // this type as a platform type, see javaSupertypes, of either nullability, unless nullable
    private fun MemberType.flexible(): MemberType = when (this) {
        is ClassType -> if (nullable == false && !isJavaPrimitive) copy(nullable = null) else this
        is TypeParameterType -> if (nullable == false) copy(nullable = null) else this
        UnknownType -> this
    }

    /**
     * Resolves a Java [type], substituting the type variables of its class.
     *
     * @param method the method declaring the [type], whose type variables are erased.
     * @param isPlatform whether the type variables are platform types, of either nullability, also where nested,
     *   like the ones of a bound of a type variable of a method which tells nothing of it: the ones of the method,
     *   like the `T!` of `U extends T`, which a Kotlin override declares as `U : T`, or `U : T?`, and the type arguments
     *   given for the ones of its class, unless nullable, like the `CharSequence!` of `T extends E` of a `Base<CharSequence>`,
     *   unlike the `String?` of a `Base<String?>`.
     */
    private fun javaType(type: JavaType, substitution: JavaSubstitution, method: Method?, isPlatform: Boolean = false): MemberType =
        when (type) {
            is Class<*> -> javaClassType(type)
            is ParameterizedType -> javaClassType(type.rawType as Class<*>).copy(
                arguments = type.actualTypeArguments.map { argument ->
                    when (argument) {
                        is WildcardType -> when {
                            argument.lowerBounds.isNotEmpty() ->
                                TypeArgument(KmVariance.IN, javaType(argument.lowerBounds[0], substitution, method, isPlatform))
                            argument.upperBounds.firstOrNull().let { it == null || it == Any::class.java } ->
                                TypeArgument(null, UnknownType)
                            else ->
                                TypeArgument(KmVariance.OUT, javaType(argument.upperBounds[0], substitution, method, isPlatform))
                        }
                        else -> TypeArgument(KmVariance.INVARIANT, javaType(argument, substitution, method, isPlatform))
                    }
                },
                outer = (type.ownerType as? ParameterizedType)?.let { javaType(it, substitution, method, isPlatform) as? ClassType }
            )
            is GenericArrayType -> arrayType(javaType(type.genericComponentType, substitution, method, isPlatform))
            is TypeVariable<*> -> {
                val declaration = type.genericDeclaration
                if (declaration is Class<*>) {
                    substitution[type]?.let { if (isPlatform) it.flexible() else it } ?: UnknownType
                } else {
                    // a type variable of the method, known only by its erasure
                    val erasure = javaErasure(type, substitution)
                    val index = (declaration as? Method)?.typeParameters?.indexOfFirst { it.name == type.name } ?: -1
                    TypeParameterType("F$index", if (isPlatform) null else false, erasure)
                }
            }
            else -> UnknownType
        }

    /**
     * The name of the class a Java [type] is erased to, or `null` if unknown:
     * the erasure of the first bound for a type variable of a method,
     * and of the substituted type argument for a type variable of a class.
     */
    private fun javaErasure(type: JavaType, substitution: JavaSubstitution): String? = when (type) {
        is Class<*> -> erasure(javaClassType(type))
        is ParameterizedType -> javaErasure(type.rawType, substitution)
        is TypeVariable<*> -> if (type.genericDeclaration is Class<*>) {
            substitution[type]?.let { erasure(it) }
        } else {
            type.bounds.firstOrNull()?.let { javaErasure(it, substitution) }
        }
        else -> null
    }

    private fun javaClassType(javaClass: Class<*>): ClassType = when {
        javaClass.isArray -> {
            val component = javaClass.componentType
            if (component.isPrimitive) primitiveArrayType(component.name) else arrayType(javaClassType(component))
        }
        else -> ClassType(
            name = javaToKotlinNames[javaClass.name] ?: kotlinClassName(javaClass),
            // the type arguments of a raw type are unknown
            arguments = javaClass.typeParameters.map { TypeArgument(null, UnknownType) },
            nullable = if (javaClass.isPrimitive) false else null,
            isJavaPrimitive = javaClass.isPrimitive
        )
    }

    /**
     * A Java array type of the [component] type, like `Array<String>`.
     */
    private fun arrayType(component: MemberType): ClassType = ClassType(
        name = "kotlin/Array",
        arguments = listOf(TypeArgument(KmVariance.INVARIANT, component)),
        nullable = null
    )

    /**
     * A Java array type of a primitive type, like `IntArray` for the [primitiveName] `int`.
     */
    private fun primitiveArrayType(primitiveName: String): ClassType =
        ClassType("kotlin/${primitiveNames.getValue(primitiveName).substringAfter('/')}Array", nullable = null)

    /**
     * The overridable methods of a Java class, which cannot be reflected,
     * read from the class file, matched by the erasure of the parameter types.
     */
    private fun asmMethods(
        javaClass: Class<*>,
        ownerPackage: String,
        substitution: JavaSubstitution
    ): List<Pair<String, Overridable>> {
        val bytes = readClassBytesByMetadataName(kotlinClassName(javaClass)) ?: return emptyList()
        val methods = readClass(bytes)?.methods ?: return emptyList()
        return asmMethods(methods, javaClass.packageName, ownerPackage, substitution, javaClass)
    }

    /**
     * The overridable [methods] of a Java class of the [packageName], read from its class file,
     * matched by the erasure of the parameter types.
     *
     * @param javaClass the Java class, if it can be loaded, telling the keys of its methods, see [javaMemberKey],
     *   and whether it is a platform class, see [Overridable.isPlatform].
     */
    private fun asmMethods(
        methods: List<DeclaredMethod>,
        packageName: String,
        ownerPackage: String,
        substitution: JavaSubstitution,
        javaClass: Class<*>? = null
    ): List<Pair<String, Overridable>> {
        val isPlatform = javaClass?.isPlatformClass == true
        return methods.mapNotNull { method ->
            val access = method.access
            val isOverridable = access and (Opcodes.ACC_STATIC or Opcodes.ACC_FINAL or Opcodes.ACC_PRIVATE or
                Opcodes.ACC_SYNTHETIC or Opcodes.ACC_BRIDGE) == 0 &&
                (access and (Opcodes.ACC_PUBLIC or Opcodes.ACC_PROTECTED) != 0 || packageName == ownerPackage) &&
                !method.name.startsWith("<")
            if (!isOverridable) return@mapNotNull null
            // the method of a malformed descriptor is unknown
            val parameterTypes = argumentTypes(method.descriptor) ?: return@mapNotNull null
            val generic = method.signature?.let { genericMethodSignature(it) }
            val parameters = parameterTypes.mapIndexed { index, parameterType ->
                val parameterSignature = generic?.parameterTypes?.getOrNull(index)
                if (parameterSignature == null) asmType(parameterType) else {
                    asmType(parameterType, parameterSignature, generic, substitution)
                }
            }
            method.name to Overridable(
                receiver = null,
                parameters = parameters,
                typeParameterCount = generic?.typeParameters?.size ?: 0,
                isJava = true,
                isPlatform = isPlatform,
                javaKey = javaClass?.let { javaMemberKey(it.name, method.name, method.descriptor) }
            )
        }
    }

    /**
     * The descriptors of the parameter types of a JVM [method], a name followed by a descriptor, and of its return type, the last one,
     * or `null` if its descriptor is malformed, see [argumentTypes].
     */
    private fun descriptorTypes(method: String): List<String>? {
        val descriptor = method.substring(method.indexOf('(').takeIf { it >= 0 } ?: return null)
        val arguments = argumentTypes(descriptor) ?: return null
        return arguments.map { it.descriptor } + descriptor.substringAfterLast(')')
    }

    /**
     * The parameter types of a method [descriptor], or `null` if it is malformed,
     * as ASM does not validate the descriptors when reading a class file.
     */
    private fun argumentTypes(descriptor: String): List<AsmType>? = try {
        // a `(` within the parameters is read as a method type, also as an array component
        AsmType.getArgumentTypes(descriptor).toList().takeIf { types ->
            types.none { type ->
                type.sort == AsmType.METHOD || (type.sort == AsmType.ARRAY && type.elementType.sort == AsmType.METHOD)
            }
        }
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    /**
     * Parses the generic [signature] of a method, or returns `null` if it is malformed,
     * so that the method is matched by its descriptor only, like a method without a generic signature.
     */
    private fun genericMethodSignature(signature: String): GenericMethodSignature? = try {
        GenericMethodSignature(signature)
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    /**
     * Resolves the type of a method parameter read from the class file,
     * its type variables, also as array components, resolved from the [generic] signature of the method:
     * the ones of the method, shadowing the ones of the class, are known only by their erasure,
     * and the ones of the class, or of its outer classes, are substituted.
     *
     * @param type the erased type, from the method descriptor.
     * @param signature the generic type, from the method signature.
     */
    private fun asmType(
        type: AsmType,
        signature: SignatureType,
        generic: GenericMethodSignature,
        substitution: JavaSubstitution
    ): MemberType = when (signature) {
        is SignatureType.Variable -> {
            val index = generic.typeParameters.indexOf(signature.name)
            if (index >= 0) {
                TypeParameterType(
                    "F$index",
                    false,
                    // the descriptor erases a type variable bounded by one of the class to the bound of the latter
                    generic.classTypeVariableBound(signature.name).let { classTypeVariable ->
                        if (classTypeVariable != null) {
                            substitution[classTypeVariable]?.let { erasure(it) }
                        } else {
                            erasure(asmType(type))
                        }
                    }
                )
            } else {
                substitution[signature.name] ?: UnknownType
            }
        }
        // an array of primitives or of classes is fully described by the descriptor,
        // like a type of a malformed class file whose signature is an array, but the descriptor is not
        is SignatureType.ArrayOf -> if (type.sort != AsmType.ARRAY || signature.component == SignatureType.Other) {
            asmType(type)
        } else {
            arrayType(asmType(AsmType.getType(type.descriptor.substring(1)), signature.component, generic, substitution))
        }
        SignatureType.Other -> asmType(type)
    }

    private fun asmType(type: AsmType): MemberType = when (type.sort) {
        AsmType.ARRAY -> if (type.dimensions == 1 && type.elementType.sort != AsmType.OBJECT) {
            primitiveArrayType(type.elementType.className)
        } else {
            arrayType(asmType(AsmType.getType(type.descriptor.substring(1))))
        }
        AsmType.OBJECT -> {
            val binaryName = type.className
            val simpleBinaryName = binaryName.substringAfterLast('.')
            // a class missing from the classpath is assumed to be nested at its `$` separators, see [assumedNestedClassName],
            // which is also a metadata name the class of this binary name is loaded by
            val assumedName = kotlinClassName(
                binaryName.substringBeforeLast('.', ""),
                assumedNestedClassName(simpleBinaryName)
            )
            ClassType(
                javaToKotlinNames[binaryName]
                    // the nesting is known from the class, as `$` can be part of a class name,
                    // so only a class whose binary name has one is loaded to tell
                    ?: (if ('$' in simpleBinaryName) loadClassByMetadataName(assumedName) else null)
                        ?.let { kotlinClassName(it) }
                    ?: assumedName,
                nullable = null
            )
        }
        else -> ClassType(primitiveNames.getValue(type.className), nullable = false, isJavaPrimitive = true)
    }

    /**
     * Parses the generic [signature] of a class, or returns `null` if it is malformed,
     * like when it bounds a type variable by no class, or names no class as a supertype, see [GenericClassSignature],
     * so that the class is read like one without a generic signature, as reflection reads a loaded one, see [javaSupertypes].
     */
    private fun genericClassSignature(signature: String): GenericClassSignature? = try {
        GenericClassSignature(signature)
    } catch (_: IllegalArgumentException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }

    /**
     * The type variables of a class known only from its class file, see [Declaration.javaClassFile],
     * mapped to the type arguments of the [supertype], or to the erasures of their bounds if the [supertype] is raw,
     * like [javaSubstitution] does for a loaded class, except for the type variables of the outer classes, unknown here.
     */
    private fun classFileSubstitution(signature: GenericClassSignature?, supertype: ClassType): JavaSubstitution {
        if (signature == null) return JavaSubstitution(emptyList())
        val typeArguments = signature.typeParameters.withIndex().associate { (index, typeVariable) ->
            typeVariable to if (supertype.isRaw) {
                lazy(LazyThreadSafetyMode.NONE) { signature.erasure(typeVariable)?.let { objectType(it) } ?: UnknownType }
            } else {
                lazyOf(supertype.arguments.getOrNull(index)?.type ?: UnknownType)
            }
        }
        return JavaSubstitution(listOf(null to typeArguments))
    }

    /**
     * The supertypes of a class known only from its class file, with the type variables of the class substituted,
     * as declared by its generic [signature], or else raw, like the reflected ones, see [javaSupertypes].
     */
    private fun classFileSupertypes(
        classFile: JavaClassFile,
        signature: GenericClassSignature?,
        substitution: JavaSubstitution
    ): List<ClassType> {
        if (signature != null) {
            val supertypes = mutableListOf<ClassType>()
            val isRead = try {
                SignatureReader(signature.signature).accept(object : SignatureVisitor(Opcodes.ASM9) {
                    override fun visitClassBound(): SignatureVisitor = ignoringSignatureVisitor
                    override fun visitInterfaceBound(): SignatureVisitor = ignoringSignatureVisitor
                    override fun visitSuperclass(): SignatureVisitor = supertypeBuilder()
                    override fun visitInterface(): SignatureVisitor = supertypeBuilder()
                    private fun supertypeBuilder() = SignatureTypeBuilder(substitution, isSupertype = true) { type ->
                        if (type is ClassType) supertypes += type
                    }
                })
                true
            } catch (_: IllegalArgumentException) {
                false
            } catch (_: IndexOutOfBoundsException) {
                false
            }
            if (isRead) return supertypes
        }
        return (listOfNotNull(classFile.superName) + classFile.interfaces).map { objectType(it).copy(isRaw = true) }
    }

    /**
     * The type of a class of the [internalName], like `java/util/Map${'$'}Entry`, as a Java type, see [asmType].
     */
    private fun objectType(internalName: String): ClassType = asmType(AsmType.getObjectType(internalName)) as ClassType

    /**
     * The type variables of a generic class signature, with their first bounds telling their erasures.
     *
     * @throws IllegalArgumentException if a bound of a type variable, or a supertype, is no type of the class signature grammar,
     *   like a primitive type, an array type or a type variable as a supertype, or a class of a name which is none,
     *   like one named like an array type, or of an empty name, see [isClassInternalName],
     *   which a malformed class file might have, and which is then neither erased to, nor inherited from,
     *   while an array type bounding a type variable, which the class signature grammar allows, unlike Java, is of an unknown erasure.
     */
    private class GenericClassSignature(val signature: String) {

        val typeParameters = mutableListOf<String>()

        /**
         * The first bounds of the type variables, by their names:
         * the internal names of the classes, or the names of other type variables, as told by [isTypeVariable].
         */
        private val firstBounds = mutableMapOf<String, Pair<String, Boolean>>()

        /**
         * The internal name of the class the [typeVariable] is erased to,
         * or `null` if unknown, like for cyclic bounds of a malformed class file, or for an array type bound.
         */
        fun erasure(typeVariable: String): String? {
            val visited = mutableSetOf<String>()
            var current = typeVariable
            while (visited.add(current)) {
                val (name, isTypeVariable) = firstBounds[current] ?: return "java/lang/Object"
                if (!isTypeVariable) return name.takeIf { it != ARRAY_BOUND }
                current = name
            }
            return null
        }

        private companion object {

            // the first bound of a type variable bounded by an array type, of an unknown erasure here
            const val ARRAY_BOUND = "["

        }

        // a supertype is no type variable, unlike a bound, declared before it is visited, see init
        private val supertypeValidator = object : ClassTypeValidator() {
            override fun visitTypeVariable(name: String) = throw IllegalArgumentException("Not a class: $name")
            override fun visitArrayType(): SignatureVisitor = throw IllegalArgumentException("Not a class: an array")
        }

        init {
            SignatureReader(signature).accept(object : SignatureVisitor(Opcodes.ASM9) {

                private fun boundCollector(): SignatureVisitor {
                    val typeParameter = typeParameters.last()
                    return object : ClassTypeValidator() {
                        private var className = ""
                        override fun visitTypeVariable(name: String) {
                            firstBounds.putIfAbsent(typeParameter, name to true)
                        }
                        override fun visitClassType(name: String) {
                            super.visitClassType(name)
                            className = name
                        }
                        override fun visitInnerClassType(name: String) {
                            className += "$$name"
                        }
                        override fun visitArrayType(): SignatureVisitor {
                            firstBounds.putIfAbsent(typeParameter, ARRAY_BOUND to false)
                            return ignoringSignatureVisitor
                        }
                        override fun visitTypeArgument(wildcard: Char): SignatureVisitor = ignoringSignatureVisitor
                        override fun visitEnd() {
                            firstBounds.putIfAbsent(typeParameter, className to false)
                        }
                    }
                }

                override fun visitFormalTypeParameter(name: String) {
                    typeParameters += name
                }

                override fun visitClassBound(): SignatureVisitor = boundCollector()

                override fun visitInterfaceBound(): SignatureVisitor = boundCollector()

                override fun visitSuperclass(): SignatureVisitor = supertypeValidator

                override fun visitInterface(): SignatureVisitor = supertypeValidator

            })
        }

        /**
         * Rejects a type which is no class, nor an interface, of a signature, see [GenericClassSignature],
         * but for a type variable, or an array type, which a bound might be, unlike a supertype, see [supertypeValidator].
         */
        private open class ClassTypeValidator : SignatureVisitor(Opcodes.ASM9) {
            override fun visitBaseType(descriptor: Char) = throw IllegalArgumentException("Not a class: $descriptor")
            override fun visitClassType(name: String) {
                if (!isClassInternalName(name)) throw IllegalArgumentException("Not a class: $name")
            }
            override fun visitTypeArgument(wildcard: Char): SignatureVisitor = ignoringSignatureVisitor
        }

    }

    /**
     * Builds a type of a generic signature, passing it to [onType] when visited,
     * with the type variables substituted, matched by the erasure of their classes, like the reflected types,
     * see [javaType].
     *
     * @param isSupertype whether this is a supertype of a class, which is raw, when generic, without type arguments.
     */
    private inner class SignatureTypeBuilder(
        private val substitution: JavaSubstitution,
        private val isSupertype: Boolean = false,
        private val onType: (MemberType) -> Unit
    ) : SignatureVisitor(Opcodes.ASM9) {

        private var internalName = ""

        private var outer: ClassType? = null

        private val arguments = mutableListOf<TypeArgument>()

        override fun visitBaseType(descriptor: Char) = onType(asmType(AsmType.getType(descriptor.toString())))

        override fun visitTypeVariable(name: String) = onType(substitution[name] ?: UnknownType)

        override fun visitArrayType(): SignatureVisitor = SignatureTypeBuilder(substitution) { component ->
            onType(
                if (component is ClassType && component.isJavaPrimitive) {
                    ClassType("kotlin/${component.name.substringAfter('/')}Array", nullable = null)
                } else {
                    arrayType(component)
                }
            )
        }

        override fun visitClassType(name: String) {
            internalName = name
        }

        override fun visitInnerClassType(name: String) {
            outer = classType()
            internalName += "$$name"
            arguments.clear()
        }

        override fun visitTypeArgument() {
            arguments += TypeArgument(null, UnknownType)
        }

        override fun visitTypeArgument(wildcard: Char): SignatureVisitor = SignatureTypeBuilder(substitution) { type ->
            arguments += when {
                wildcard == EXTENDS && type is ClassType && type.name == "kotlin/Any" -> TypeArgument(null, UnknownType)
                wildcard == EXTENDS -> TypeArgument(KmVariance.OUT, type)
                wildcard == SUPER -> TypeArgument(KmVariance.IN, type)
                else -> TypeArgument(KmVariance.INVARIANT, type)
            }
        }

        override fun visitEnd() {
            val type = classType()
            onType(if (isSupertype && arguments.isEmpty() && outer == null) type.copy(isRaw = true) else type)
        }

        private fun classType(): ClassType = objectType(internalName).copy(arguments = arguments.toList(), outer = outer)

    }

    /**
     * A type of a generic signature, as far as it is needed to resolve the type variables,
     * which can be the types of parameters, or array components.
     */
    private sealed interface SignatureType {

        data class Variable(val name: String) : SignatureType

        data class ArrayOf(val component: SignatureType) : SignatureType

        /**
         * A class or a primitive type, fully described by the descriptor, as only its erasure is matched.
         */
        data object Other : SignatureType

    }

    /**
     * Collects a type of a generic signature, passing it to [onType] when visited.
     */
    private class SignatureTypeCollector(private val onType: (SignatureType) -> Unit) : SignatureVisitor(Opcodes.ASM9) {

        override fun visitTypeVariable(name: String) = onType(SignatureType.Variable(name))

        override fun visitArrayType(): SignatureVisitor = SignatureTypeCollector { onType(SignatureType.ArrayOf(it)) }

        override fun visitBaseType(descriptor: Char) = onType(SignatureType.Other)

        override fun visitClassType(name: String) = onType(SignatureType.Other)

        // the type arguments of a class type are visited by this visitor otherwise
        override fun visitTypeArgument(wildcard: Char): SignatureVisitor = ignoringSignatureVisitor

    }

    /**
     * The type parameters of a generic method signature, the generic types of its parameters,
     * and the type variables bounding the type parameters, for the type parameters whose first bound is a type variable.
     */
    private class GenericMethodSignature(signature: String) {

        val typeParameters = mutableListOf<String>()

        val parameterTypes = mutableListOf<SignatureType>()

        private val firstBounds = mutableMapOf<String, SignatureType>()

        /**
         * The type variable of the class bounding the [typeVariable] of the method, directly or through other ones,
         * or `null` if it is bounded by a class.
         */
        fun classTypeVariableBound(typeVariable: String): String? {
            val visited = mutableSetOf<String>()
            var current = typeVariable
            while (current in typeParameters) {
                if (!visited.add(current)) return null
                current = (firstBounds[current] as? SignatureType.Variable)?.name ?: return null
            }
            return current
        }

        init {
            SignatureReader(signature).accept(object : SignatureVisitor(Opcodes.ASM9) {

                private fun boundCollector(): SignatureVisitor {
                    val typeParameter = typeParameters.last()
                    return SignatureTypeCollector { firstBounds.putIfAbsent(typeParameter, it) }
                }

                override fun visitFormalTypeParameter(name: String) {
                    typeParameters += name
                }

                override fun visitClassBound(): SignatureVisitor = boundCollector()

                override fun visitInterfaceBound(): SignatureVisitor = boundCollector()

                override fun visitParameterType(): SignatureVisitor = SignatureTypeCollector { parameterTypes += it }

                override fun visitReturnType(): SignatureVisitor = ignoringSignatureVisitor

                override fun visitExceptionType(): SignatureVisitor = ignoringSignatureVisitor

            })
        }

    }

    private companion object {

        /**
         * The characters of a module name replaced with `_` in the mangled JVM names of its internal members.
         */
        val nonIdentifierCharacters = Regex("[^\\p{L}\\p{Digit}]")

        /**
         * Visits a part of a generic signature which is not needed, its default methods doing nothing.
         */
        val ignoringSignatureVisitor = object : SignatureVisitor(Opcodes.ASM9) {}

        /**
         * The JVM methods of the collection interfaces not visible in Kotlin:
         * `toArray`, and the members of the JDK 21 sequenced collections,
         * which the standard library, compiled against JDK 8, declares without overriding them.
         */
        val hiddenCollectionMethods = setOf(
            "toArray", "addFirst", "addLast", "getFirst", "getLast", "removeFirst", "removeLast", "reversed"
        )

        /**
         * The JVM methods of the collection interfaces visible only on the mutable Kotlin collection types.
         */
        val mutatingCollectionMethods = setOf(
            "add", "addAll", "remove", "removeAll", "retainAll", "clear", "removeIf", "replaceAll", "sort", "set",
            "put", "putAll", "putIfAbsent", "replace", "compute", "computeIfAbsent", "computeIfPresent", "merge",
            "setValue"
        )

        val primitiveNames = mapOf(
            "boolean" to "kotlin/Boolean",
            "char" to "kotlin/Char",
            "byte" to "kotlin/Byte",
            "short" to "kotlin/Short",
            "int" to "kotlin/Int",
            "float" to "kotlin/Float",
            "long" to "kotlin/Long",
            "double" to "kotlin/Double",
            "void" to "kotlin/Unit"
        )

    }

}

/**
 * The name of the class within its package, like `Map.Entry`, where the nested classes are separated with `.`,
 * resolved from the declaring classes, as `$` of the binary name can also be part of a class name.
 */
internal fun Class<*>.nestedClassName(): String {
    val declaringClass = try {
        declaringClass
    } catch (_: LinkageError) {
        // the outer class is missing from the classpath, like in a shaded or shrunk jar
        return nestedClassNameWithoutDeclaringClass()
    }
    return declaringClass?.let { "${it.nestedClassName()}.$simpleName" } ?: name.substringAfterLast('.')
}

/**
 * The [nestedClassName] of a class whose declaring class cannot be loaded, neither its simple name reflected,
 * read from the `InnerClasses` attribute of its class file, which lists the enclosing classes as well,
 * or, if it cannot be read, by the [assumedNestedClassName].
 */
private fun Class<*>.nestedClassNameWithoutDeclaringClass(): String {
    val internalName = name.replace('.', '/')
    // the internal names of the nested classes mapped to their outer class and simple name
    val innerClasses = mutableMapOf<String, Pair<String, String>>()
    (classLoader ?: ClassLoader.getSystemClassLoader()).readClassBytes(name)?.let { bytes ->
        try {
            classReader(bytes).accept(object : ClassVisitor(Opcodes.ASM9) {
                override fun visitInnerClass(name: String, outerName: String?, innerName: String?, access: Int) {
                    if (outerName != null && innerName != null) innerClasses[name] = outerName to innerName
                }
            }, ClassReader.SKIP_CODE or ClassReader.SKIP_DEBUG or ClassReader.SKIP_FRAMES)
        } catch (_: Exception) {
            // judged by the name only
        }
    }
    if (internalName !in innerClasses) return assumedNestedClassName(name.substringAfterLast('.'))
    fun nestedName(name: String): String = innerClasses[name]
        ?.let { (outerName, innerName) -> "${nestedName(outerName)}.$innerName" }
        ?: name.substringAfterLast('/')
    return nestedName(internalName)
}

/**
 * The name of a class within its package, like `Outer.Nested`, assumed from its [simpleBinaryName],
 * like `Outer${'$'}Nested`, when the nesting cannot be told from the class or its class file:
 * every `$` following another character of the name separates the nested classes,
 * while the one starting a name, like of `Outer${'$'}${'$'}serializer`, is a part of it.
 */
private fun assumedNestedClassName(simpleBinaryName: String): String =
    simpleBinaryName.replace(nestedClassSeparator, ".")

/**
 * A `$` of a binary name assumed to separate nested classes: one following another character than `$`,
 * and followed by any character.
 */
private val nestedClassSeparator = Regex("(?<=[^$])\\$(?=.)")

/**
 * The Kotlin class name, like `kotlin/collections/Map.Entry`, of a fully qualified name, like of a built-in type,
 * whose package segments start with a lowercase letter, unlike the names of the classes.
 */
internal fun kotlinClassName(qualifiedName: String): String {
    val segments = qualifiedName.split('.')
    val packageSize = segments.indexOfFirst { it.first().isUpperCase() }.coerceAtLeast(0)
    return kotlinClassName(
        segments.take(packageSize).joinToString("."),
        segments.drop(packageSize).joinToString(".")
    )
}

internal fun kotlinClassName(javaClass: Class<*>): String =
    kotlinClassName(javaClass.packageName, javaClass.nestedClassName())

/**
 * The Kotlin class name, like `java/util/Map.Entry`, of the [packageName] and the [name] of a class within it,
 * where the nested classes are separated with `.`.
 */
internal fun kotlinClassName(packageName: String, name: String): String =
    if (packageName.isEmpty()) name else "${packageName.replace('.', '/')}/$name"

/**
 * The key of a method of a Java class of the binary [className], named [name], of the JVM [descriptor],
 * like `java.lang.Throwable#printStackTrace(Ljava/io/PrintStream;)V`, see [OverrideResolver.overriddenJavaMembers].
 */
internal fun javaMemberKey(className: String, name: String, descriptor: String): String = "$className#$name$descriptor"

/**
 * Whether this JVM type is a primitive one, like `int`, see [jvmPrimitives].
 */
internal val AsmType.isPrimitive: Boolean get() = sort in AsmType.BOOLEAN..AsmType.DOUBLE

/**
 * Whether each parameter of the JVM method [descriptor] is of a primitive type, see [OverrideResolver.overriddenMembers].
 */
internal fun jvmPrimitives(descriptor: String): List<Boolean> = AsmType.getArgumentTypes(descriptor).map { it.isPrimitive }

/**
 * Whether each value parameter of the Kotlin [function] is of a primitive type on the JVM, as told by its JVM signature,
 * but its continuation, if suspend, or else by its types, a not nullable class type of a primitive one, like `Int`,
 * of a built-in type, which has no JVM signature, see [OverrideResolver.overriddenMembers].
 */
internal fun jvmPrimitives(function: KmFunction): List<Boolean> {
    val count = function.valueParameters.size
    val primitives = function.signature?.descriptor?.let { jvmPrimitives(it) }?.let { if (function.isSuspend) it.dropLast(1) else it }
    return primitives?.takeIf { it.size >= count }?.takeLast(count) ?: function.valueParameters.map { parameter ->
        val name = (parameter.type.classifier as? KmClassifier.Class)?.name
        parameter.varargElementType == null && !parameter.type.isNullable && name in PRIMITIVE_CLASS_NAMES
    }
}

// the built-in types of the primitive types on the JVM, see jvmPrimitives
internal val PRIMITIVE_CLASS_NAMES: Set<String> =
    listOf("Boolean", "Byte", "Short", "Char", "Int", "Long", "Float", "Double").mapTo(HashSet()) { "kotlin/$it" }

/**
 * The key of a [function] of the [owner] class, like `kotlin/collections/List#context() fun get(kotlin/Int)`,
 * telling it apart from the other members of the class, its overloads, by its parameter types, see [memberKeyType],
 * a type parameter by its name, the same for the declaration of the class read from its class file,
 * and the one of a built-in type in the `.kotlin_builtins` resources,
 * or by its id, like `?0`, when it is not the one of the [owner], nor of the [function],
 * like a type parameter of the outer class of an inner class, which the overloads might differ by only,
 * like `f(x: T)` and `f(x: U)` of `Outer<T : Number, U : CharSequence>.Inner`.
 */
internal fun memberKey(owner: KmClass, function: KmFunction): String =
    "${owner.name}#${memberSignature(function, keyTypeParameters(owner, function.typeParameters))}"

/**
 * The key of a [property] of the [owner] class, like `kotlin/collections/List#val size`, see [memberKey] of a function.
 */
internal fun memberKey(owner: KmClass, property: KmProperty): String =
    "${owner.name}#${memberSignature(property, keyTypeParameters(owner, property.typeParameters))}"

/**
 * The part of the key of a [function], see [memberKey], telling it apart from its overloads,
 * like `context() fun get(kotlin/Int)`, its type parameters named by the [typeParameters], by their ids.
 */
@OptIn(ExperimentalContextParameters::class)
internal fun memberSignature(function: KmFunction, typeParameters: Map<Int, String>): String {
    val contexts = function.contextParameters.joinToString(",") { it.type.memberKeyType(typeParameters) }
    val receiver = function.receiverParameterType?.let { "${it.memberKeyType(typeParameters)}." }.orEmpty()
    val parameters = function.valueParameters.joinToString(",") { it.type.memberKeyType(typeParameters) }
    return "context($contexts) fun $receiver${function.name}($parameters)"
}

/**
 * The part of the key of a [property], see [memberKey], like `val size`, see [memberSignature] of a function.
 */
internal fun memberSignature(property: KmProperty, typeParameters: Map<Int, String>): String {
    val receiver = property.receiverParameterType?.let { "${it.memberKeyType(typeParameters)}." }.orEmpty()
    return "val $receiver${property.name}"
}

/**
 * The names of the type parameters of the [owner] class, and of its member, the [memberTypeParameters], by their ids.
 */
private fun keyTypeParameters(owner: KmClass, memberTypeParameters: List<KmTypeParameter>): Map<Int, String> =
    owner.typeParameters.associate { it.id to it.name } + memberTypeParameters.associate { it.id to it.name }

/**
 * This type in a member key, see [memberKey], like `kotlin/collections/List<T>?`:
 * its classifier, a type parameter by its name, with its type arguments and its nullability,
 * also definitely not nullable, like `T&Any`,
 * as overloads might differ only by them, like `f(x: Int)` and `f(x: Int?)`, or `f(x: T)` and `f(x: T & Any)`.
 */
internal fun KmType.memberKeyType(typeParameters: Map<Int, String>): String = buildString {
    append(
        when (val classifier = classifier) {
            is KmClassifier.Class -> classifier.name
            is KmClassifier.TypeAlias -> classifier.name
            is KmClassifier.TypeParameter -> typeParameters[classifier.id] ?: "?${classifier.id}"
        }
    )
    if (arguments.isNotEmpty()) {
        append(arguments.joinToString(",", "<", ">") { argument ->
            val type = argument.type ?: return@joinToString "*"
            val variance = when (argument.variance) {
                KmVariance.IN -> "in "
                KmVariance.OUT -> "out "
                else -> ""
            }
            variance + type.memberKeyType(typeParameters)
        })
    }
    if (isNullable) append('?')
    if (isDefinitelyNonNull) append("&Any")
}

/**
 * Whether a class of this name might be relocated by shading, unlike the built-in types and the JDK classes,
 * named alike by the metadata and by the class file, and unlike a local class, which is no supertype of a member.
 */
// the members of kotlin.Any called on an instance of a class whose supertype kotlinc cannot find, see callableAnyMembers
private val ANY_MEMBERS_CALLABLE = setOf("toString", "hashCode")

private val String.isRelocatable: Boolean
    get() = !startsWith("kotlin/") && !startsWith("java/") && !startsWith(".")

// a class type of a method descriptor, like `Lcom/example/Event;`
private val DESCRIPTOR_CLASS_NAME = Regex("L([^;]+);")

/**
 * The internal names of the classes of the descriptor of a JVM [method], a name followed by the descriptor,
 * like `com/example/Event` of `onLoad(Lcom/example/Event;)V`, not of its name, which might look like a class type.
 */
private fun methodClassNames(method: String): List<String> =
    DESCRIPTOR_CLASS_NAME.findAll(method, method.indexOf('(').coerceAtLeast(0)).map { it.groupValues[1] }.toList()

/**
 * This JVM method, a name followed by a descriptor, with the classes of its descriptor named by the [transform] of their names,
 * its name left as it is, see [methodClassNames].
 */
private fun String.withMethodClassNames(transform: (String) -> String): String {
    val descriptor = indexOf('(').takeIf { it >= 0 } ?: return this
    return substring(0, descriptor) + DESCRIPTOR_CLASS_NAME.replace(substring(descriptor)) { "L" + transform(it.groupValues[1]) + ";" }
}

/**
 * This JVM method with the classes of its descriptor named by their simple names, like `on(LEvent;)V`,
 * the same for a method of a relocated class file and for the JVM signature of the Kotlin metadata,
 * as a class relocated by shading keeps its simple name.
 */
private fun methodShape(method: String): String = method.withMethodClassNames { it.substringAfterLast('/') }

/**
 * The pairs, like the metadata names and the JVM names of the relocated classes,
 * of the first ones paired with only one second one, the other ones not told.
 */
private fun <A, B> Iterable<Pair<A, B>>.uniquePairs(): Map<A, B> =
    groupBy({ it.first }, { it.second })
        .mapNotNull { (first, seconds) -> seconds.distinct().singleOrNull()?.let { first to it } }
        .toMap()

/**
 * The package of a class named by its Kotlin or JVM internal name, like `com/example` of `com/example/Foo`,
 * empty for the root package.
 */
private fun packageOf(name: String): String = name.substringBeforeLast('/', "")

/**
 * The class named by the internal [relativeName], like `Foo` or `sub/Foo`, in the package of the [packageName],
 * which might be the root package.
 */
private fun inPackage(packageName: String, relativeName: String): String =
    if (packageName.isEmpty()) relativeName else "$packageName/$relativeName"

/**
 * The name of a class, like `com/example/Outer.Nested` of the metadata, or `com/example/Outer${'$'}Nested` of the JVM,
 * named alike by both, as its JVM internal name, without the leading '.' of a local class.
 */
private fun internalNameOf(name: String): String = name.removePrefix(".").replace('.', '$')

/**
 * The relocation of the classes a class refers to, like by shading, which rewrites their binary names in its class file,
 * like `shaded.com.example.Foo`, but not its Kotlin metadata, still referring to them like `com/example/Foo`:
 * of the class itself, with the classes of its package, see [of],
 * and of its dependencies, as its class file tells, see [withDependencies],
 * by the [packages] they are relocated from and to, by their Kotlin names, like `com/example` to `shaded/com/example`,
 * also of their subpackages, as a shading tool relocates a package with its subpackages,
 * and by the [classes] relocated from or to the root package, one by one, by the names of their top-level classes,
 * like `Listener` to `shaded/Listener`, as the root package, containing every other one, cannot be relocated as a whole,
 * or relocated apart from their packages, like `p/lib/Event` to `p/app/shaded/p/lib/ev/Event`, next to `p/lib` relocated
 * to `p/app/shaded/p/lib`, which tell the name of a class before its package does,
 * while the other classes of the [rootPackages], relocated to the root package, might be found there too,
 * when not found otherwise, see [locatedInRootPackage], but are not translated back.
 * When the relocation of the class itself prepends a [prefix] to its package, like `shaded/`,
 * it is prepended to the other packages too,
 * and when it removes one, the [removedPrefix], like `com/example/` of `com/example/app` relocated to `app`,
 * the other packages might be relocated alike, which is only guessed when matching the types, see [guessedUnlocated],
 * as the class of a package which is not relocated would be looked up in vain,
 * while a class excluded from the relocation is still found by its metadata name, see `OverrideResolver`,
 * and so are the [excluded] ones, which the class file refers to by their metadata names,
 * and the nested classes of the [excludedOuters], kept by their JVM internal names, see [internalNameOf],
 * as they are checked also for the names of the descriptors,
 * while the nested classes of the [untoldOuters], of the metadata names, are relocated with their packages, but not told, see [tells].
 */
internal class Relocation private constructor(
    private val packages: Map<String, String>,
    private val prefix: String?,
    private val excluded: Set<String> = emptySet(),
    private val classes: Map<String, String> = emptyMap(),
    private val rootPackages: Set<String> = emptySet(),
    private val removedPrefix: String? = null,
    private val excludedOuters: Set<String> = emptySet(),
    private val untoldOuters: Set<String> = emptySet()
) {

    // the root package, to which the other classes of the root packages are relocated too, is not translated back,
    // as a class of the root package might not be relocated, its names only guessed, see guessedUnlocated
    private val unlocatedPackages: Map<String, String> =
        inverse(packages.toList()).let { if (rootPackages.isEmpty()) it else it - "" }

    private val unlocatedClasses: Map<String, String> = inverse(classes.toList())

    /**
     * Whether the class of the [name] is [excluded] from this relocation, or nested in one of the [excludedOuters].
     */
    private fun isExcluded(name: String): Boolean {
        if (excluded.isEmpty() && excludedOuters.isEmpty()) return false
        val internalName = internalNameOf(name)
        if (internalName in excluded) return true
        return isNestedIn(internalName, excludedOuters)
    }

    /**
     * Whether this relocation tells the name the class of the [metadataName] is found by, see [located],
     * not only guessed by the [prefix], or that it is [excluded] from the relocation,
     * unless it is nested in one of the [untoldOuters].
     */
    fun tells(metadataName: String): Boolean {
        if (isExcluded(metadataName)) return true
        if (untoldOuters.isNotEmpty() && isNestedIn(internalNameOf(metadataName), untoldOuters)) return false
        val name = metadataName.removePrefix(".")
        return relocatedClass(name, classes) != null || relocated(name, packages) != null
    }

    /**
     * The name the class of the [metadataName] is found by, when relocated with this one, like by [locatedNameOf],
     * or `null` if it is not known to be relocated, or relocated to the name of no class, see [isClassInternalName],
     * like `[ib/Base`, by the supertype a malformed class file names so, which no class is found by.
     */
    fun located(metadataName: String): String? {
        if (isExcluded(metadataName)) return null
        // the leading '.' of a local class, see locatedNameOf, is not part of its package
        val localPrefix = if (metadataName.startsWith('.')) "." else ""
        val name = metadataName.removePrefix(".")
        val relocated = relocatedClass(name, classes) ?: relocated(name, packages)
        return when {
            relocated != null -> if (isClassInternalName(relocated)) localPrefix + relocated else null
            prefix != null && !name.startsWith(prefix) -> localPrefix + prefix + name
            else -> null
        }
    }

    /**
     * The name the class of the [metadataName] might be found by in the root package, when the other classes of its package
     * are relocated there, see [rootPackages], or `null` if they are not, looked up only when it is not found otherwise,
     * as the class might not be relocated with them, while a class of the root package of the same name might be there.
     */
    fun locatedInRootPackage(metadataName: String): String? {
        if (rootPackages.isEmpty() || packageOf(metadataName.removePrefix(".")) !in rootPackages) return null
        if (isExcluded(metadataName)) return null
        return (if (metadataName.startsWith('.')) "." else "") + metadataName.substringAfterLast('/')
    }

    /**
     * Whether the class of the [metadataName] might be the one of the [jvmName] of the same simple name, named so by this relocation:
     * either by the [jvmName] itself, or by the name it is found by, see [located],
     * or by the name the metadata would, or might, refer to it by, see [unlocated] and [guessedUnlocated],
     * or by any other name, unless the relocation tells the one it is found by, see [tells], not only guessed by the prefix,
     * or the one the metadata refers to the [jvmName] by.
     */
    fun mightBeRelocated(metadataName: String, jvmName: String): Boolean {
        if (jvmName == metadataName || located(metadataName) == jvmName) return true
        val unlocated = unlocated(jvmName)
        if (unlocated == metadataName || guessedUnlocated(jvmName) == metadataName) return true
        return unlocated == jvmName && jvmName.substringAfterLast('/') == metadataName.substringAfterLast('/') &&
            !tells(metadataName)
    }

    /**
     * The name the Kotlin metadata refers to the class of the [locatedName] by, the inverse of [located],
     * like to a type of a Java member, named by its relocated JVM name,
     * unless the class of that name is found by another one, like `s1/sub/Listener${'$'}Callback`,
     * translated back to `lib/sub/Listener${'$'}Callback` by `lib/` relocated to `s1/`, while `lib/sub/` is relocated to `s2/`,
     * so that it is not the class the Kotlin metadata would refer to by that name, but another one, kept by its own name.
     */
    fun unlocated(locatedName: String): String {
        if (isExcluded(locatedName)) return locatedName
        val localPrefix = if (locatedName.startsWith('.')) "." else ""
        val name = locatedName.removePrefix(".")
        val unlocated = relocatedClass(name, unlocatedClasses)
            ?: relocated(name, unlocatedPackages)
            ?: if (prefix != null && name.startsWith(prefix)) name.removePrefix(prefix) else name
        if (unlocated != name && located(unlocated).let { it != null && it != name }) return locatedName
        return localPrefix + unlocated
    }

    /**
     * The name the Kotlin metadata might refer to the class of the [locatedName] by, when not known, see [unlocated],
     * to match the types by either name, or `null` if it cannot be guessed:
     * with the [removedPrefix] of the relocation of the class itself, like `com/example/lib/Event` of `lib/Event`,
     * or in the package relocated to the root package, see [rootPackages], like `lib/Event` of `Event`, if there is only one,
     * as the class might not be relocated, unlike the classes found by their relocated names, see [located],
     * which a guessed name would look up in vain, or take for a genuine class of the root package.
     */
    fun guessedUnlocated(locatedName: String): String? {
        if (unlocated(locatedName) != locatedName) return null
        if (isExcluded(locatedName)) return null
        val localPrefix = if (locatedName.startsWith('.')) "." else ""
        val name = locatedName.removePrefix(".")
        if (!name.isRelocatable) return null
        return localPrefix + when {
            packageOf(name).isEmpty() -> inPackage(rootPackages.singleOrNull() ?: return null, name)
            removedPrefix != null && !name.startsWith(removedPrefix) -> removedPrefix + name
            else -> return null
        }
    }

    /**
     * A JVM method of a relocated class file, a name followed by a descriptor, like `on(Lshaded/com/example/Event;)V`,
     * with the class types named like in the JVM signatures of the Kotlin metadata, see [unlocated].
     */
    fun unlocatedDescriptor(method: String): String = method.withMethodClassNames { unlocated(it) }

    /**
     * This relocation, also of the [dependencies], the packages relocated from and to, as the class file tells,
     * unless relocated by this one, and of the [dependencyClasses], relocated from or to the root package,
     * with the [dependencyRootPackages] relocated there, and of the [excluded] classes, which the class file refers to by their metadata names,
     * also of the classes nested in the [excludedOuters], while the names of the classes nested in the [untoldOuters] are not told,
     * see [tells].
     */
    fun withDependencies(
        dependencies: Map<String, String>,
        excluded: Set<String>,
        dependencyClasses: Map<String, String> = emptyMap(),
        dependencyRootPackages: Set<String> = emptySet(),
        excludedOuters: Set<String> = emptySet(),
        untoldOuters: Collection<String> = emptySet()
    ): Relocation = Relocation(
        dependencies + packages, prefix, this.excluded + excluded.map { internalNameOf(it) }, dependencyClasses + classes,
        dependencyRootPackages + rootPackages, removedPrefix, this.excludedOuters + excludedOuters.map { internalNameOf(it) },
        this.untoldOuters + untoldOuters.map { internalNameOf(it) }
    )

    companion object {

        /**
         * The relocation of the class of the [metadataName] found by the [locatedName], or `null` if it is not relocated.
         */
        fun of(metadataName: String, locatedName: String): Relocation? {
            val metadataPackage = packageOf(metadataName.removePrefix("."))
            val locatedPackage = packageOf(locatedName.removePrefix("."))
            if (metadataPackage == locatedPackage) return null
            return Relocation(
                // the root package, containing every other one, is relocated by the prefix
                packages = if (metadataPackage.isEmpty()) emptyMap() else mapOf(metadataPackage to locatedPackage),
                prefix = when {
                    metadataPackage.isEmpty() -> "$locatedPackage/"
                    locatedPackage.endsWith("/$metadataPackage") -> locatedPackage.removeSuffix(metadataPackage)
                    else -> null
                },
                removedPrefix = if (locatedPackage.isNotEmpty() && metadataPackage.endsWith("/$locatedPackage")) {
                    metadataPackage.removeSuffix(locatedPackage)
                } else {
                    null
                }
            )
        }

        /**
         * The relocation of only the [dependencies] and the [dependencyClasses] of a class which is not relocated itself,
         * see [withDependencies], or `null` if there are none.
         */
        fun ofDependencies(
            dependencies: Map<String, String>,
            excluded: Set<String>,
            dependencyClasses: Map<String, String> = emptyMap(),
            dependencyRootPackages: Set<String> = emptySet(),
            excludedOuters: Set<String> = emptySet(),
            untoldOuters: Collection<String> = emptySet()
        ): Relocation? =
            if (dependencies.isEmpty() && dependencyClasses.isEmpty()) null
            else Relocation(
                dependencies, prefix = null, excluded.mapTo(HashSet()) { internalNameOf(it) }, dependencyClasses, dependencyRootPackages,
                excludedOuters = excludedOuters.mapTo(HashSet()) { internalNameOf(it) },
                untoldOuters = untoldOuters.mapTo(HashSet()) { internalNameOf(it) }
            )

        /**
         * The inverse of the [relocations], from and to, without the ones relocated to the same name,
         * which cannot be translated back.
         */
        private fun inverse(relocations: List<Pair<String, String>>): Map<String, String> =
            relocations.map { (from, to) -> to to from }.uniquePairs()

        /**
         * The [name] with its top-level class, like `Outer` of `Outer.Nested` or `Outer${'$'}Nested`,
         * replaced like by the [classes], or `null` if they do not contain it.
         */
        private fun relocatedClass(name: String, classes: Map<String, String>): String? {
            if (classes.isEmpty()) return null
            val simpleName = name.lastIndexOf('/') + 1
            val nested = name.indexOfAny(charArrayOf('.', '$'), simpleName).takeIf { it >= 0 } ?: name.length
            return classes[name.substring(0, nested)]?.let { it + name.substring(nested) }
        }

        /**
         * The [name] with its package, or the closest enclosing package, replaced like by the [packages],
         * either of which might be the root package, or `null` if none of them contains it.
         * A class of the root package is relocated only by the root package itself, as the root package,
         * containing every other one, would tell no relocated package apart,
         * and a package relocated to the root package relocates only its own classes, not the ones of its subpackages,
         * whose relocated names, like `sub/Event` of `test/sub/Event`, could not be translated back,
         * nor are they relocated by an enclosing package.
         */
        private fun relocated(name: String, packages: Map<String, String>): String? {
            if (packages.isEmpty()) return null
            var packageName = packageOf(name)
            if (packageName.isEmpty()) return packages[""]?.let { inPackage(it, name) }
            while (packageName.isNotEmpty()) {
                packages[packageName]?.let { relocated ->
                    return if (relocated.isEmpty() && packageName != packageOf(name)) null
                    else inPackage(relocated, name.substring(packageName.length + 1))
                }
                packageName = packageOf(packageName)
            }
            return null
        }

        /**
         * Whether the class of the JVM [internalName] is nested, at any depth, in one of the [outers], named by their JVM internal names.
         */
        private fun isNestedIn(internalName: String, outers: Set<String>): Boolean {
            if (outers.isEmpty()) return false
            var nested = internalName.indexOf('$', internalName.lastIndexOf('/') + 1)
            while (nested >= 0) {
                if (internalName.substring(0, nested) in outers) return true
                nested = internalName.indexOf('$', nested + 1)
            }
            return false
        }

        /**
         * The top-level class of a class named by its JVM internal name, like `Outer` of `Outer${'$'}Nested`,
         * by which the [classes] of the root package are relocated.
         */
        fun topLevelClassOf(name: String): String =
            name.substring(0, name.indexOf('$', name.lastIndexOf('/') + 1).takeIf { it >= 0 } ?: name.length)

    }

}
