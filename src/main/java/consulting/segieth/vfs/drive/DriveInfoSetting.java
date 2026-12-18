package consulting.segieth.vfs.drive;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** Was sich dieser Rechner zu den Laufwerksdateien merkt: seine Kennung, die letzte Nummer je Laufwerk. */
@Entity
@Table(name = "drive_info_setting")
public class DriveInfoSetting {

    @Id
    @Column(name = "setting_name", length = 300)
    private String name;

    @Column(name = "setting_value", nullable = false, length = 300)
    private String value;

    protected DriveInfoSetting() {}

    public DriveInfoSetting(String name, String value) {
        this.name = name;
        this.value = value;
    }

    public String getValue() { return value; }
    public void setValue(String value) { this.value = value; }
}
