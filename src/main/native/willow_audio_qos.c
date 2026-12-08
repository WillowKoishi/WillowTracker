#include <jni.h>
#include <pthread.h>

JNIEXPORT jint JNICALL Java_willow_music_tracker_adapter_MacAudioQos_setInteractive(JNIEnv *env, jclass type) {
    return pthread_set_qos_class_self_np(QOS_CLASS_USER_INTERACTIVE, 0);
}
