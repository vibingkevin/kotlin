#ifndef KONAN_ENTRYPOINTS_H
#define KONAN_ENTRYPOINTS_H
#ifdef __cplusplus
extern "C" {
#endif
#ifdef __cplusplus
typedef bool            entryPoints_KBoolean;
#else
typedef _Bool           entryPoints_KBoolean;
#endif
typedef unsigned short     entryPoints_KChar;
typedef signed char        entryPoints_KByte;
typedef short              entryPoints_KShort;
typedef int                entryPoints_KInt;
typedef long long          entryPoints_KLong;
typedef unsigned char      entryPoints_KUByte;
typedef unsigned short     entryPoints_KUShort;
typedef unsigned int       entryPoints_KUInt;
typedef unsigned long long entryPoints_KULong;
typedef float              entryPoints_KFloat;
typedef double             entryPoints_KDouble;
typedef float __attribute__ ((__vector_size__ (16))) entryPoints_KVector128;
typedef void*              entryPoints_KNativePtr;
struct entryPoints_KType;
typedef struct entryPoints_KType entryPoints_KType;

typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_Byte;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_Short;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_Int;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_Long;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_Float;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_Double;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_Char;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_Boolean;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_Unit;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_UByte;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_UShort;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_UInt;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_kotlin_ULong;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_entry_points_Foo;
typedef struct {
  entryPoints_KNativePtr pinned;
} entryPoints_kref_entry_points_Wildcard;


typedef struct {
  /* Service functions. */
  void (*DisposeStablePointer)(entryPoints_KNativePtr ptr);
  void (*DisposeString)(const char* string);
  entryPoints_KBoolean (*IsInstance)(entryPoints_KNativePtr ref, const entryPoints_KType* type);
  entryPoints_kref_kotlin_Byte (*createNullableByte)(entryPoints_KByte);
  entryPoints_KByte (*getNonNullValueOfByte)(entryPoints_kref_kotlin_Byte);
  entryPoints_kref_kotlin_Short (*createNullableShort)(entryPoints_KShort);
  entryPoints_KShort (*getNonNullValueOfShort)(entryPoints_kref_kotlin_Short);
  entryPoints_kref_kotlin_Int (*createNullableInt)(entryPoints_KInt);
  entryPoints_KInt (*getNonNullValueOfInt)(entryPoints_kref_kotlin_Int);
  entryPoints_kref_kotlin_Long (*createNullableLong)(entryPoints_KLong);
  entryPoints_KLong (*getNonNullValueOfLong)(entryPoints_kref_kotlin_Long);
  entryPoints_kref_kotlin_Float (*createNullableFloat)(entryPoints_KFloat);
  entryPoints_KFloat (*getNonNullValueOfFloat)(entryPoints_kref_kotlin_Float);
  entryPoints_kref_kotlin_Double (*createNullableDouble)(entryPoints_KDouble);
  entryPoints_KDouble (*getNonNullValueOfDouble)(entryPoints_kref_kotlin_Double);
  entryPoints_kref_kotlin_Char (*createNullableChar)(entryPoints_KChar);
  entryPoints_KChar (*getNonNullValueOfChar)(entryPoints_kref_kotlin_Char);
  entryPoints_kref_kotlin_Boolean (*createNullableBoolean)(entryPoints_KBoolean);
  entryPoints_KBoolean (*getNonNullValueOfBoolean)(entryPoints_kref_kotlin_Boolean);
  entryPoints_kref_kotlin_Unit (*createNullableUnit)(void);
  entryPoints_kref_kotlin_UByte (*createNullableUByte)(entryPoints_KUByte);
  entryPoints_KUByte (*getNonNullValueOfUByte)(entryPoints_kref_kotlin_UByte);
  entryPoints_kref_kotlin_UShort (*createNullableUShort)(entryPoints_KUShort);
  entryPoints_KUShort (*getNonNullValueOfUShort)(entryPoints_kref_kotlin_UShort);
  entryPoints_kref_kotlin_UInt (*createNullableUInt)(entryPoints_KUInt);
  entryPoints_KUInt (*getNonNullValueOfUInt)(entryPoints_kref_kotlin_UInt);
  entryPoints_kref_kotlin_ULong (*createNullableULong)(entryPoints_KULong);
  entryPoints_KULong (*getNonNullValueOfULong)(entryPoints_kref_kotlin_ULong);

  /* User functions. */
  struct {
    struct {
      struct {
        struct {
          struct {
            entryPoints_KInt (*get_selectedProperty)(entryPoints_kref_entry_points_Foo thiz);
            void (*selectedFunction)(entryPoints_kref_entry_points_Foo thiz);
          } Foo;
          struct {
            entryPoints_KInt (*get_includedProperty)(entryPoints_kref_entry_points_Wildcard thiz);
            void (*includedFunction)(entryPoints_kref_entry_points_Wildcard thiz);
          } Wildcard;
          entryPoints_KInt (*get_targetProperty)();
          void (*commonFunction)();
        } points;
      } entry;
    } root;
  } kotlin;
} entryPoints_ExportedSymbols;
extern entryPoints_ExportedSymbols* entryPoints_symbols(void);
#ifdef __cplusplus
}  /* extern "C" */
#endif
#endif  /* KONAN_ENTRYPOINTS_H */
