package com.qiluo.common.enums;

/**
 * 业务操作类型
 * 
 * @author qiluo
 */
public enum BusinessType
{
    /**
     * 其它
     */
    OTHER(0),

    /**
     * 新增
     */
    INSERT(1),

    /**
     * 修改
     */
    UPDATE(2),

    /**
     * 删除
     */
    DELETE(3),

    /**
     * 授权
     */
    GRANT(4),

    /**
     * 导出
     */
    EXPORT(5),

    /**
     * 导入
     */
    IMPORT(6),

    /**
     * 强退
     */
    FORCE(7),

    /**
     * 清空数据（8 为已裁剪的"生成代码"空号，保留以保证存量 oper_log 与字典 sys_oper_type 的 value 对齐）
     */
    CLEAN(9);

    /** 落库编码（对齐 sys_oper_type 字典 value，勿改回 ordinal） */
    private final int code;

    BusinessType(int code)
    {
        this.code = code;
    }

    public int getCode()
    {
        return this.code;
    }
}
