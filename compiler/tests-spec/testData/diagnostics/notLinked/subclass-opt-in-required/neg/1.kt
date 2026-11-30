/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (NEGATIVE)
 *
 * SECTIONS: subclass-opt-in-required
 * NUMBER: 1
 * DESCRIPTION: Inheritance and usage opt-in requirements are enforced
 * ISSUES: KT-53427
 */

// TESTCASE NUMBER: 1

@RequiresOptIn
annotation class ApiMarker

@SubclassOptInRequired(ApiMarker::class)
interface InterfaceOptInApi

interface InterfaceOptInApiInheritorA: <!OPT_IN_TO_INHERITANCE_ERROR!>InterfaceOptInApi<!>

@OptIn(ApiMarker::class)
interface InterfaceOptInApiInheritorB: InterfaceOptInApi

@SubclassOptInRequired(ApiMarker::class)
interface InterfaceOptInApiInheritorC: InterfaceOptInApi

@ApiMarker
interface InterfaceOptInApiInheritorD: InterfaceOptInApi

interface InterfaceOptInApiInheritorE: InterfaceOptInApiInheritorB
interface InterfaceOptInApiInheritorF: <!OPT_IN_TO_INHERITANCE_ERROR!>InterfaceOptInApiInheritorC<!>
interface InterfaceOptInApiInheritorG: <!OPT_IN_USAGE_ERROR!>InterfaceOptInApiInheritorD<!>

fun useSiteTestInterfaces(
    d: <!OPT_IN_USAGE_ERROR!>InterfaceOptInApiInheritorD<!>,
) {}

annotation class NotOptInAnnotation

@SubclassOptInRequired(<!SUBCLASS_OPT_IN_ARGUMENT_IS_NOT_MARKER!>NotOptInAnnotation::class<!>)
open class IncorrectSubclassOptInArgumentMarker

<!SUBCLASS_OPT_IN_INAPPLICABLE!>@SubclassOptInRequired(ApiMarker::class)<!>
class Klass
