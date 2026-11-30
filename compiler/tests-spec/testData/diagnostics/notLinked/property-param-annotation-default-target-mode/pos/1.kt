// LANGUAGE: +PropertyParamAnnotationDefaultTargetMode

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: property-param-annotation-default-target-mode
 * NUMBER: 1
 * DESCRIPTION: Constructor parameter annotations are applied to the property without migration warnings
 * ISSUES: KT-73255
 */

@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.PROPERTY)
annotation class ParamProperty

@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD)
annotation class ParamField

@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.PROPERTY, AnnotationTarget.FIELD)
annotation class ParamPropertyField

class My(
    @ParamProperty
    @ParamField
    @ParamPropertyField
    val x: Int
)
