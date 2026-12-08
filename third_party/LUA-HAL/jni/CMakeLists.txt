add_library(lua_hal_jni SHARED native/lua_hal_jni.c)
target_include_directories(lua_hal_jni PRIVATE ${JNI_INCLUDE_DIRS} "${CMAKE_SOURCE_DIR}/Include")
target_link_libraries(lua_hal_jni PRIVATE lua_mcu)

if(WIN32)
  set_target_properties(lua_hal_jni PROPERTIES PREFIX "")
endif()

if(MSVC)
  target_compile_options(lua_hal_jni PRIVATE /W3)
else()
  target_compile_options(lua_hal_jni PRIVATE -Wall -Wextra)
endif()

if(BUILD_TESTING)
  find_package(Java COMPONENTS Runtime Development REQUIRED)
  set(JNI_CLASS_DIR "${CMAKE_CURRENT_BINARY_DIR}/classes")
  set(JNI_CLASS_STAMP "${CMAKE_CURRENT_BINARY_DIR}/jni-classes.stamp")
  file(GLOB JNI_JAVA_SOURCES CONFIGURE_DEPENDS
       "${CMAKE_CURRENT_SOURCE_DIR}/java/com/luamcu/jni/*.java"
       "${CMAKE_CURRENT_SOURCE_DIR}/test/*.java")

  add_custom_command(
    OUTPUT "${JNI_CLASS_STAMP}"
    COMMAND ${CMAKE_COMMAND} -E make_directory "${JNI_CLASS_DIR}"
    COMMAND "${Java_JAVAC_EXECUTABLE}" -encoding UTF-8 -d "${JNI_CLASS_DIR}" ${JNI_JAVA_SOURCES}
    COMMAND ${CMAKE_COMMAND} -E touch "${JNI_CLASS_STAMP}"
    DEPENDS ${JNI_JAVA_SOURCES}
    VERBATIM)
  add_custom_target(lua_jni_classes ALL DEPENDS "${JNI_CLASS_STAMP}")

  add_test(NAME jni_bridge
           COMMAND "${Java_JAVA_EXECUTABLE}"
                   "-Djava.library.path=$<TARGET_FILE_DIR:lua_hal_jni>"
                   -cp "${JNI_CLASS_DIR}" com.luamcu.jni.JniBridgeTest)
  set_tests_properties(jni_bridge PROPERTIES TIMEOUT 60)
endif()
