#ifndef KONAN_ENTRYPOINTSMULTI_H
#define KONAN_ENTRYPOINTSMULTI_H
#ifdef __cplusplus
extern "C" {
#endif
#ifdef __cplusplus
typedef bool            entryPointsMulti_KBoolean;
#else
typedef _Bool           entryPointsMulti_KBoolean;
#endif
typedef unsigned short     entryPointsMulti_KChar;
typedef signed char        entryPointsMulti_KByte;
typedef short              entryPointsMulti_KShort;
typedef int                entryPointsMulti_KInt;
typedef long long          entryPointsMulti_KLong;
typedef unsigned char      entryPointsMulti_KUByte;
typedef unsigned short     entryPointsMulti_KUShort;
typedef unsigned int       entryPointsMulti_KUInt;
typedef unsigned long long entryPointsMulti_KULong;
typedef float              entryPointsMulti_KFloat;
typedef double             entryPointsMulti_KDouble;
typedef float __attribute__ ((__vector_size__ (16))) entryPointsMulti_KVector128;
typedef void*              entryPointsMulti_KNativePtr;
struct entryPointsMulti_KType;
typedef struct entryPointsMulti_KType entryPointsMulti_KType;

typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_Byte;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_Short;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_Int;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_Long;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_Float;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_Double;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_Char;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_Boolean;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_Unit;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_UByte;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_UShort;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_UInt;
typedef struct {
  entryPointsMulti_KNativePtr pinned;
} entryPointsMulti_kref_kotlin_ULong;


typedef struct {
  /* Service functions. */
  void (*DisposeStablePointer)(entryPointsMulti_KNativePtr ptr);
  void (*DisposeString)(const char* string);
  entryPointsMulti_KBoolean (*IsInstance)(entryPointsMulti_KNativePtr ref, const entryPointsMulti_KType* type);
  entryPointsMulti_kref_kotlin_Byte (*createNullableByte)(entryPointsMulti_KByte);
  entryPointsMulti_KByte (*getNonNullValueOfByte)(entryPointsMulti_kref_kotlin_Byte);
  entryPointsMulti_kref_kotlin_Short (*createNullableShort)(entryPointsMulti_KShort);
  entryPointsMulti_KShort (*getNonNullValueOfShort)(entryPointsMulti_kref_kotlin_Short);
  entryPointsMulti_kref_kotlin_Int (*createNullableInt)(entryPointsMulti_KInt);
  entryPointsMulti_KInt (*getNonNullValueOfInt)(entryPointsMulti_kref_kotlin_Int);
  entryPointsMulti_kref_kotlin_Long (*createNullableLong)(entryPointsMulti_KLong);
  entryPointsMulti_KLong (*getNonNullValueOfLong)(entryPointsMulti_kref_kotlin_Long);
  entryPointsMulti_kref_kotlin_Float (*createNullableFloat)(entryPointsMulti_KFloat);
  entryPointsMulti_KFloat (*getNonNullValueOfFloat)(entryPointsMulti_kref_kotlin_Float);
  entryPointsMulti_kref_kotlin_Double (*createNullableDouble)(entryPointsMulti_KDouble);
  entryPointsMulti_KDouble (*getNonNullValueOfDouble)(entryPointsMulti_kref_kotlin_Double);
  entryPointsMulti_kref_kotlin_Char (*createNullableChar)(entryPointsMulti_KChar);
  entryPointsMulti_KChar (*getNonNullValueOfChar)(entryPointsMulti_kref_kotlin_Char);
  entryPointsMulti_kref_kotlin_Boolean (*createNullableBoolean)(entryPointsMulti_KBoolean);
  entryPointsMulti_KBoolean (*getNonNullValueOfBoolean)(entryPointsMulti_kref_kotlin_Boolean);
  entryPointsMulti_kref_kotlin_Unit (*createNullableUnit)(void);
  entryPointsMulti_kref_kotlin_UByte (*createNullableUByte)(entryPointsMulti_KUByte);
  entryPointsMulti_KUByte (*getNonNullValueOfUByte)(entryPointsMulti_kref_kotlin_UByte);
  entryPointsMulti_kref_kotlin_UShort (*createNullableUShort)(entryPointsMulti_KUShort);
  entryPointsMulti_KUShort (*getNonNullValueOfUShort)(entryPointsMulti_kref_kotlin_UShort);
  entryPointsMulti_kref_kotlin_UInt (*createNullableUInt)(entryPointsMulti_KUInt);
  entryPointsMulti_KUInt (*getNonNullValueOfUInt)(entryPointsMulti_kref_kotlin_UInt);
  entryPointsMulti_kref_kotlin_ULong (*createNullableULong)(entryPointsMulti_KULong);
  entryPointsMulti_KULong (*getNonNullValueOfULong)(entryPointsMulti_kref_kotlin_ULong);

  /* User functions. */
  struct {
    struct {
      struct {
        struct {
          struct {
            void (*f1)();
            void (*f2)();
          } multi;
        } points;
      } entry;
    } root;
  } kotlin;
} entryPointsMulti_ExportedSymbols;
extern entryPointsMulti_ExportedSymbols* entryPointsMulti_symbols(void);
#ifdef __cplusplus
}  /* extern "C" */
#endif
#endif  /* KONAN_ENTRYPOINTSMULTI_H */
