// LANGUAGE: +AnnotationAllUseSiteTarget

/*
 * KOTLIN DIAGNOSTICS NOT LINKED SPEC TEST (POSITIVE)
 *
 * SECTIONS: annotation-all-use-site-target
 * NUMBER: 1
 * DESCRIPTION: The all use-site target is applicable on a property
 * ISSUES: KT-73256
 */

annotation class Default

class My(
    @all:Default
    val x: Int
)
