/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: subclass-opt-in-required
 * NUMBER: 1
 * DESCRIPTION: Inheritance opt-in requirements are propagated through subclasses correctly
 * ISSUES: KT-53427
 */

@RequiresOptIn
annotation class ApiMarker

@SubclassOptInRequired(ApiMarker::class)
interface InterfaceOptInApi

@OptIn(ApiMarker::class)
interface InterfaceOptInApiInheritorB: InterfaceOptInApi

@SubclassOptInRequired(ApiMarker::class)
interface InterfaceOptInApiInheritorC: InterfaceOptInApi

@ApiMarker
interface InterfaceOptInApiInheritorD: InterfaceOptInApi

interface InterfaceOptInApiInheritorE: InterfaceOptInApiInheritorB

fun useSiteTestInterfaces(
    o: InterfaceOptInApi,
    b: InterfaceOptInApiInheritorB,
    c: InterfaceOptInApiInheritorC,
    e: InterfaceOptInApiInheritorE,
) {}
