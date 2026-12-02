package com.fssc.bank.async.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fssc.bank.async.entity.BankAsyncRequest;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface BankAsyncRequestMapper extends BaseMapper<BankAsyncRequest> {
}
