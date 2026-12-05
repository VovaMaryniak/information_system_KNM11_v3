package ua.knm.netpulse.domain;

/**
 * Рівень ієрархії об'єктів моніторингу: країна ⊃ область ⊃ (частково) провайдер/ASN.
 */
public enum EntityType {
    COUNTRY, REGION, ASN;

    /**
     * Визначає тип за ключем сутності: {@code UA} — країна, {@code UA-30} — область,
     * {@code AS15895} — автономна система.
     *
     * @param key канонічний ключ
     * @return тип сутності
     */
    public static EntityType ofKey(String key) {
        if (key == null) {
            throw new IllegalArgumentException("Entity key is null");
        }
        if (key.startsWith("AS")) {
            return ASN;
        }
        if (key.contains("-")) {
            return REGION;
        }
        return COUNTRY;
    }
}
