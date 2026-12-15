package openmsme.payroll.domain;

/** The employer's own details, printed on payslips and on the remittance schedules. */
public record Employer(String name, String address, String tin, String sssEmployerNumber,
        String philHealthEmployerNumber, String pagIbigEmployerNumber) {

    public Employer {
        name = Employee.text(name, 120);
        address = Employee.text(address, 200);
        tin = Employee.text(tin, 40);
        sssEmployerNumber = Employee.text(sssEmployerNumber, 40);
        philHealthEmployerNumber = Employee.text(philHealthEmployerNumber, 40);
        pagIbigEmployerNumber = Employee.text(pagIbigEmployerNumber, 40);
    }

    public static final Employer BLANK = new Employer("", "", "", "", "", "");

    public String displayName() {
        return name.isEmpty() ? "(employer name not set)" : name;
    }
}
