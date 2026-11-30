// WITH_STDLIB

/*
 * KOTLIN CODEGEN BOX SPEC TEST (POSITIVE)
 *
 * SPEC VERSION: 1.9-rfc+0.1
 * MAIN LINK: syntax-and-grammar, lexical-grammar, string-mode-grammar -> paragraph 2 -> sentence 2
 * NUMBER: 2
 * DESCRIPTION: TRIPLE_QUOTE_OPEN empty multiline string - verifies that triple-quoted empty string is correctly parsed
 *              as an empty string literal with proper content and length
 */
package syntax.grammar.p111.pos2

// TESTCASE NUMBER: 1
fun box(): String {
    // 1. Validate the contents of an empty three-quoted string
    val emptyTripleQuote = """"""
    
    // 2. Verify length (empty string length should be 0)
    if (emptyTripleQuote.length != 0) {
        return "NOK"
    }
    
    // 3. Validate Content (should be an empty string)
    if (emptyTripleQuote != "") {
        return "NOK"
    }
    
    // 4. Verify the type (should be String)
    if (emptyTripleQuote !is String) {
        return "NOK"
    }
    
    return "OK"
}
