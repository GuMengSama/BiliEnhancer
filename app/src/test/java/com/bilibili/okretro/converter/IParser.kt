package com.bilibili.okretro.converter

import retrofit2.Converter

interface IParser<T> : Converter<Any, T>
