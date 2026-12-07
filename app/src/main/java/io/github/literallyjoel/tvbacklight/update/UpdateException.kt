package io.github.literallyjoel.tvbacklight.update

/** A failed update step. [message] is short and safe to show on the TV. */
class UpdateException(message: String) : Exception(message)
