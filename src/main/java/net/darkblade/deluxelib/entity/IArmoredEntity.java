package net.darkblade.deluxelib.entity;

/**
 * Interface for any entity that can have an armored variant.
 */
public interface IArmoredEntity {

    /**
     * Returns whether the entity is wearing armor.
     */
    boolean isArmored();

    /**
     * Sets the armor state of the entity.
     */
    void setArmored(boolean armored);
}